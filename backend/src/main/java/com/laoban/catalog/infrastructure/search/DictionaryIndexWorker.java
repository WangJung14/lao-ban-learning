package com.laoban.catalog.infrastructure.search;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.catalog.infrastructure.search.DictionaryIndexOutbox.Claim;
import com.laoban.catalog.infrastructure.search.DictionaryIndexOutbox.Cursor;
import com.laoban.catalog.infrastructure.search.DictionaryIndexOutbox.Row;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Opt-in private index builder. No search routing or publication dependency. */
@Component
@EnableScheduling
@ConditionalOnProperty(name = "search.index.worker.enabled", havingValue = "true")
public class DictionaryIndexWorker {
    private final DictionaryIndexOutbox outbox;
    private final ObjectMapper json;
    private final HttpClient client;
    private final URI endpoint;
    private final String apiKey;
    private java.util.UUID reconcileCursor;

    public DictionaryIndexWorker(
            DictionaryIndexOutbox outbox,
            ObjectMapper json,
            @Value("${search.index.worker.url:http://127.0.0.1:19210}") String url,
            @Value("${search.index.worker.api-key:}") String apiKey) {
        this.outbox = outbox;
        this.json = json;
        this.endpoint = URI.create(url);
        this.apiKey = apiKey;
        boolean loopback =
                endpoint.getHost() != null
                        && List.of("127.0.0.1", "localhost", "[::1]").contains(endpoint.getHost());
        if (endpoint.getHost() == null
                || endpoint.getUserInfo() != null
                || endpoint.getQuery() != null
                || endpoint.getFragment() != null
                || !(endpoint.getPath().isEmpty() || endpoint.getPath().equals("/"))
                || !("https".equals(endpoint.getScheme())
                        || ("http".equals(endpoint.getScheme()) && loopback))
                || (!loopback && apiKey.isBlank())) {
            throw new IllegalArgumentException(
                    "Search worker requires HTTPS and API key outside loopback");
        }
        client =
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(5))
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .build();
    }

    @Scheduled(fixedDelayString = "${search.index.worker.interval-ms:30000}")
    public void poll() {
        outbox.claim()
                .ifPresent(
                        c -> {
                            try {
                                build(c);
                                metric("ready");
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                                outbox.fail(c, "INTERRUPTED");
                            } catch (Exception e) {
                                // Never persist remote response bodies, credentials or content.
                                outbox.fail(c, "INDEX_BUILD_FAILED");
                                metric("build_failure");
                            }
                        });
    }

    /** Bounded rolling audit: only definitive missing/count/write-block drift withdraws READY. */
    @Scheduled(fixedDelayString = "${search.index.worker.reconcile-ms:300000}")
    public synchronized void reconcile() {
        var batch = outbox.readyBatch(reconcileCursor);
        if (batch.isEmpty()) {
            reconcileCursor = null;
            return;
        }
        for (var ready : batch) {
            reconcileCursor = ready.release();
            try {
                if (!ready.index().matches("laoban-dict-v1-" + ready.release() + "-[0-9a-f-]{36}"))
                    continue;
                var count = send("GET", "/" + ready.index() + "/_count", null, "application/json");
                if (count.path("_shards").path("failed").asInt(-1) != 0
                        || count.path("_shards").path("successful").asInt(-1) != 1
                        || count.path("_shards").path("total").asInt(-1) != 1
                        || !count.path("count").isIntegralNumber()) continue;
                var settings =
                        send(
                                "GET",
                                "/" + ready.index() + "/_settings?flat_settings=true",
                                null,
                                "application/json");
                var indexSettings = settings.path(ready.index()).path("settings");
                if (!indexSettings.isObject()) continue;
                var block = indexSettings.path("index.blocks.write");
                if (count.path("count").asLong() != ready.count()
                        || !block.asText().equals("true")) {
                    if (outbox.invalidate(ready, "INDEX_DRIFT")) metric("drift");
                }
            } catch (MissingIndex e) {
                if (outbox.invalidate(ready, "INDEX_MISSING")) metric("missing");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception e) {
                // Transport, authorization or partial responses do not prove corruption.
                metric("probe_failure");
                return;
            }
        }
        if (batch.size() < 10) reconcileCursor = null;
    }

    private static void metric(String outcome) {
        io.micrometer.core.instrument.Metrics.counter(
                        "laoban.dictionary.index.worker", "outcome", outcome)
                .increment();
    }

    void build(Claim claim) throws Exception {
        long deadline = System.nanoTime() + Duration.ofMinutes(10).toNanos();
        String index = "laoban-dict-v1-" + claim.release() + "-" + claim.token();
        guard(claim, deadline);
        // Never overwrite an existing generation; retry gets a new fenced token/name.
        try (var mapping = new ClassPathResource("search/dictionary-v1.json").getInputStream()) {
            send(
                    "PUT",
                    "/" + index,
                    new String(mapping.readAllBytes(), StandardCharsets.UTF_8),
                    "application/json");
        }
        long words = 0, characters = 0, keys = 0;
        Cursor after = null;
        var expected = MessageDigest.getInstance("SHA-256");
        while (true) {
            guard(claim, deadline);
            List<Row> page = outbox.page(claim, after);
            if (page.isEmpty()) break;
            StringBuilder ndjson = new StringBuilder();
            for (Row row : page) {
                ndjson.append(
                                json.writeValueAsString(
                                        Map.of("create", Map.of("_id", row.document().id()))))
                        .append('\n');
                ndjson.append(json.writeValueAsString(row.document().source())).append('\n');
                hash(expected, row);
                if (row.cursor().type().equals("WORD")) words++;
                else characters++;
                keys += row.keyCount();
            }
            JsonNode bulk =
                    send("POST", "/" + index + "/_bulk", ndjson.toString(), "application/x-ndjson");
            if (!bulk.path("errors").isBoolean()
                    || bulk.path("errors").asBoolean()
                    || bulk.path("items").size() != page.size())
                throw new IllegalStateException("Bulk incomplete");
            for (int i = 0; i < page.size(); i++) {
                var item = bulk.path("items").get(i).path("create");
                if (item.path("status").asInt() != 201
                        || !page.get(i).document().id().equals(item.path("_id").asText()))
                    throw new IllegalStateException("Bulk item mismatch");
            }
            after = page.getLast().cursor();
        }
        if (words != claim.words() || characters != claim.characters() || keys != claim.keys())
            throw new IllegalStateException("Sealed projection count mismatch");
        guard(claim, deadline);
        var block = send("PUT", "/" + index + "/_block/write", null, "application/json");
        if (!block.path("acknowledged").asBoolean()
                || !block.path("shards_acknowledged").asBoolean())
            throw new IllegalStateException("Write block not acknowledged");
        var refresh = send("POST", "/" + index + "/_refresh", null, "application/json");
        if (refresh.path("_shards").path("failed").asInt(-1) != 0)
            throw new IllegalStateException("Refresh failure");
        var count = send("GET", "/" + index + "/_count", null, "application/json");
        if (count.path("_shards").path("failed").asInt(-1) != 0
                || count.path("count").asLong(-1) != words + characters)
            throw new IllegalStateException("Remote count mismatch");

        // Verify every stored source, not merely the number of successful bulk items.
        var verified = MessageDigest.getInstance("SHA-256");
        after = null;
        long checked = 0;
        while (true) {
            guard(claim, deadline);
            List<Row> page = outbox.page(claim, after);
            if (page.isEmpty()) break;
            var ids = page.stream().map(r -> r.document().id()).toList();
            var docs =
                    send(
                                    "POST",
                                    "/" + index + "/_mget?realtime=false",
                                    json.writeValueAsString(Map.of("ids", ids)),
                                    "application/json")
                            .path("docs");
            if (docs.size() != page.size())
                throw new IllegalStateException("Verification count mismatch");
            for (int i = 0; i < page.size(); i++) {
                var remote = docs.get(i);
                var local = page.get(i);
                JsonNode source = json.valueToTree(local.document().source());
                if (!remote.path("found").asBoolean()
                        || !local.document().id().equals(remote.path("_id").asText())
                        || !source.equals(remote.path("_source")))
                    throw new IllegalStateException("Remote source mismatch");
                hash(verified, local);
                checked++;
            }
            after = page.getLast().cursor();
        }
        String checksum = HexFormat.of().formatHex(expected.digest());
        if (checked != words + characters
                || !checksum.equals(HexFormat.of().formatHex(verified.digest())))
            throw new IllegalStateException("Manifest mismatch");
        guard(claim, deadline);
        if (!outbox.complete(claim, index, checked, checksum))
            throw new IllegalStateException("Lease or visibility changed");
        // No alias or public routing yet. Failed/uncertain attempts are quarantined by name,
        // not deleted here: deletion after uncertain DB commit could destroy a ready generation.
    }

    private void hash(MessageDigest digest, Row row) throws Exception {
        digest.update(
                json.writeValueAsBytes(
                        new TreeMap<>(
                                Map.of(
                                        "id",
                                        row.document().id(),
                                        "source",
                                        new TreeMap<>(row.document().source())))));
        digest.update((byte) '\n');
    }

    private void guard(Claim claim, long deadline) {
        if (System.nanoTime() - deadline >= 0 || !outbox.eligible(claim))
            throw new IllegalStateException("Lease, deadline or visibility changed");
    }

    private static final class MissingIndex extends RuntimeException {}

    private JsonNode send(String method, String path, String body, String type) throws Exception {
        var builder =
                HttpRequest.newBuilder(endpoint.resolve(path))
                        .timeout(Duration.ofSeconds(30))
                        .header("Content-Type", type);
        if (!apiKey.isBlank()) builder.header("Authorization", "ApiKey " + apiKey);
        var response =
                client.send(
                        builder.method(
                                        method,
                                        body == null
                                                ? HttpRequest.BodyPublishers.noBody()
                                                : HttpRequest.BodyPublishers.ofString(
                                                        body, StandardCharsets.UTF_8))
                                .build(),
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() == 404 && method.equals("GET")) {
            var error = json.readTree(response.body()).path("error");
            if ("index_not_found_exception".equals(error.path("type").asText())
                    && path.startsWith("/" + error.path("index").asText() + "/")
                    && !error.path("index").asText().isBlank()) throw new MissingIndex();
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300)
            throw new IllegalStateException("Search engine request failed");
        return json.readTree(response.body());
    }
}
