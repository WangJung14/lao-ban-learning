package com.laoban.catalog.infrastructure.persistence;

import static com.laoban.catalog.infrastructure.persistence.CatalogReadSupport.optional;
import static com.laoban.catalog.infrastructure.persistence.CatalogReadSupport.word;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.catalog.application.model.CatalogDtos.Reading;
import com.laoban.catalog.application.model.CatalogDtos.SearchItem;
import com.laoban.catalog.domain.CatalogSearch;
import com.laoban.catalog.domain.DictionaryRanking;
import com.laoban.catalog.infrastructure.persistence.JdbcRankedSearch.Hit;
import com.laoban.catalog.infrastructure.persistence.JdbcRankedSearch.RankedPage;
import com.laoban.catalog.infrastructure.search.DictionaryIndexDocument;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Scoped, opt-in search accelerator. SQL is authoritative; never returns ES content directly. */
@Component
@ConditionalOnProperty(name = "search.index.reader.enabled", havingValue = "true")
public class ElasticsearchRankedSearch {
    private static final int WINDOW = 10000;
    private static final int[][] WEIGHTS = {
        {1000, 800, 600, 1},
        {1000, 800, 600, 0},
        {900, 700, 550, 0},
        {950, 750, 0, 0},
        {850, 650, 500, 0}
    };
    private final JdbcTemplate jdbc;
    private final CatalogReadSupport support;
    private final ObjectMapper json;
    private final URI endpoint;
    private final String apiKey;
    private final HttpClient client;
    private final SearchResilience resilience;

    public ElasticsearchRankedSearch(
            JdbcTemplate jdbc, ObjectMapper json, String url, String apiKey) {
        this(jdbc, json, url, apiKey, 20, 3, 30);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public ElasticsearchRankedSearch(
            JdbcTemplate jdbc,
            ObjectMapper json,
            @Value("${search.index.reader.url:http://127.0.0.1:19210}") String url,
            @Value("${search.index.reader.api-key:}") String apiKey,
            @Value("${search.index.reader.max-in-flight:20}") int maxInFlight,
            @Value("${search.index.reader.failure-threshold:3}") int failureThreshold,
            @Value("${search.index.reader.cooldown-seconds:30}") int cooldownSeconds) {
        this.resilience =
                new SearchResilience(
                        maxInFlight,
                        failureThreshold,
                        Duration.ofSeconds(cooldownSeconds),
                        System::nanoTime);
        this.jdbc = jdbc;
        this.json = json;
        this.support = new CatalogReadSupport(jdbc, json);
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
                    "Search reader requires HTTPS and API key outside loopback");
        }
        this.client =
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofMillis(500))
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .build();
    }

    record Manifest(
            UUID release,
            UUID level,
            String digest,
            String index,
            long words,
            long characters,
            String checksum) {
        Manifest(
                UUID release,
                UUID level,
                String digest,
                String index,
                long words,
                long characters) {
            this(release, level, digest, index, words, characters, "");
        }
    }

    record Candidate(String type, UUID id, int revision, int rank) {}

    record Candidates(List<Candidate> hits, long total) {}

    private Optional<Manifest> manifest(CatalogSearch q) {
        return jdbc
                .query(
                        """
SELECT v.release_id,v.level_id,o.content_digest,o.index_name,p.word_count,p.character_count,o.manifest_sha256
FROM visible_catalog_levels v
JOIN catalog_release_seals s ON s.release_id=v.release_id AND s.kind='MANAGED'
JOIN dictionary_search_projections p ON p.release_id=v.release_id AND p.normalizer_version=2
 AND p.content_digest=s.content_digest AND p.word_count=s.word_count AND p.character_count=s.character_count
JOIN dictionary_index_outbox o ON o.release_id=v.release_id AND o.content_digest=p.content_digest
 AND o.state='READY' AND o.document_count=p.word_count+p.character_count
 AND o.manifest_sha256 IS NOT NULL
WHERE (?::uuid IS NULL OR v.release_id=?) AND (?::uuid IS NULL OR v.level_id=?)
AND (?::uuid IS NOT NULL OR (SELECT count(*) FROM visible_catalog_levels scope
    WHERE (?::uuid IS NULL OR scope.level_id=?))=1)
""",
                        (r, i) ->
                                new Manifest(
                                        r.getObject("release_id", UUID.class),
                                        r.getObject("level_id", UUID.class),
                                        r.getString("content_digest"),
                                        r.getString("index_name"),
                                        r.getLong("word_count"),
                                        r.getLong("character_count"),
                                        r.getString("manifest_sha256")),
                        q.releaseId(),
                        q.releaseId(),
                        q.levelId(),
                        q.levelId(),
                        q.releaseId(),
                        q.levelId(),
                        q.levelId())
                .stream()
                .findFirst();
    }

    static boolean supported(CatalogSearch q, String type) {
        return q.releaseId() != null
                && !q.keyword().isBlank()
                && List.of("ALL", "WORD", "CHARACTER").contains(type)
                && (long) q.page() * q.size() + q.size() <= WINDOW;
    }

    /** Empty Optional means use the existing complete SQL implementation. */
    Optional<RankedPage> trySearch(CatalogSearch q, String type) {
        if (q.keyword().isBlank()
                || !List.of("ALL", "WORD", "CHARACTER").contains(type)
                || (long) q.page() * q.size() + q.size() > WINDOW
                || (org.springframework.transaction.support.TransactionSynchronizationManager
                                .isActualTransactionActive()
                        || org.springframework.transaction.support.TransactionSynchronizationManager
                                .isSynchronizationActive())) {
            metric("unsupported");
            return Optional.empty();
        }
        var ready = manifest(q);
        if (ready.isEmpty()) {
            metric("not_ready");
            return Optional.empty();
        }
        Manifest m = ready.get();
        // A singleton visible scope is equivalent to explicit release ranking. Multiple visible
        // releases (including unready or legacy ones) retain SQL cross-release deduplication.
        var scoped =
                new CatalogSearch(
                        q.keyword(), q.levelId(), q.topicId(), q.page(), q.size(), m.release());
        var permit = resilience.acquire();
        if (permit == null) {
            metric("circuit_or_busy");
            return Optional.empty();
        }
        Boolean healthy = null;
        try {
            require(
                    m.index()
                            .matches(
                                    "laoban-dict-v1-"
                                            + m.release()
                                            + "-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"));
            var response = request(m, queryBody(scoped, type, m));
            var candidates = parse(response, scoped, type, m);
            // Fresh autocommit visibility check after remote I/O, before content hydration.
            if (manifest(q).filter(m::equals).isEmpty()) {
                healthy = true;
                metric("visibility_changed");
                return Optional.empty();
            }
            var hydrated = hydrate(scoped, candidates.hits());
            // Final fresh check catches revocation/rebuild during hydration.
            if (manifest(q).filter(m::equals).isEmpty()) {
                healthy = true;
                metric("visibility_changed");
                return Optional.empty();
            }
            healthy = true;
            metric("es_success");
            return Optional.of(new RankedPage(hydrated, candidates.total()));
        } catch (MissingIndex e) {
            // Only definitive missing-index response for this concrete generation triggers repair.
            // A stale reader cannot withdraw a newer READY generation.
            jdbc.update(
                    """
UPDATE dictionary_index_outbox SET state='PENDING',attempts=0,available_at=clock_timestamp(),
 index_name=NULL,document_count=NULL,manifest_sha256=NULL,last_error='INDEX_MISSING'
WHERE release_id=? AND content_digest=? AND state='READY' AND index_name=? AND manifest_sha256=?
""",
                    m.release(),
                    m.digest(),
                    m.index(),
                    m.checksum());
            healthy = false;
            metric("missing_index");
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            metric("interrupted");
            throw new com.laoban.catalog.domain.CatalogException(
                    com.laoban.catalog.domain.CatalogException.Kind.UNAVAILABLE,
                    "Search interrupted");
        } catch (java.io.IOException | InvalidSearch | IllegalArgumentException e) {
            healthy = false;
            metric("remote_or_integrity_failure");
            return Optional.empty();
        } finally {
            resilience.finish(permit, healthy);
        }
    }

    private static void metric(String outcome) {
        io.micrometer.core.instrument.Metrics.counter(
                        "laoban.dictionary.search.route", "outcome", outcome)
                .increment();
    }

    private JsonNode request(Manifest m, Map<String, Object> body)
            throws java.io.IOException, InterruptedException {
        var builder =
                HttpRequest.newBuilder(
                                endpoint.resolve(
                                        "/"
                                                + m.index()
                                                + "/_search?allow_partial_search_results=false"))
                        .timeout(Duration.ofSeconds(2))
                        .header("Content-Type", "application/json");
        if (!apiKey.isBlank()) builder.header("Authorization", "ApiKey " + apiKey);
        var response =
                client.send(
                        builder.POST(
                                        HttpRequest.BodyPublishers.ofString(
                                                json.writeValueAsString(body)))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
        require(response.body().length() <= 1_000_000);
        if (response.statusCode() == 404) {
            var error = json.readTree(response.body()).path("error");
            if ("index_not_found_exception".equals(error.path("type").asText())
                    && m.index().equals(error.path("index").asText())) throw new MissingIndex();
        }
        require(response.statusCode() == 200);
        return json.readTree(response.body());
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace("*", "\\*").replace("?", "\\?");
    }

    static Map<String, Object> queryBody(CatalogSearch q, String type, Manifest m) {
        if (!supported(q, type)) throw new IllegalArgumentException("Unsupported ES search scope");
        var keys = DictionaryRanking.prepare(q.keyword()).keys();
        String[] needles = {
            keys.hanzi(), keys.hanzi(), keys.plainPinyin(), keys.tonePinyin(), keys.vietnamese()
        };
        List<Object> filters = new ArrayList<>();
        Map.of(
                        "release",
                        m.release().toString(),
                        "digest",
                        m.digest(),
                        "level",
                        m.level().toString(),
                        "schema",
                        1,
                        "rank_version",
                        1,
                        "normalizer",
                        2)
                .forEach((k, v) -> filters.add(Map.of("term", Map.of(k, v))));
        if (!type.equals("ALL")) filters.add(Map.of("term", Map.of("type", type)));
        if (q.topicId() != null)
            filters.add(Map.of("term", Map.of("topic", q.topicId().toString())));
        List<Object> clauses = new ArrayList<>();
        for (int i = 0; i < needles.length; i++) {
            String n = needles[i];
            if (n.isEmpty()) continue;
            String ch = DictionaryIndexDocument.CHANNELS.get(i);
            int[] w = WEIGHTS[i];
            clauses.add(scored(Map.of("term", Map.of(ch, n)), 2 * w[0] + w[3]));
            clauses.add(
                    scored(
                            Map.of(
                                    "wildcard",
                                    Map.of(ch + "_wc", Map.of("value", escape(n) + "*"))),
                            2 * w[1] + w[3]));
            if (w[2] > 0)
                clauses.add(
                        scored(
                                Map.of(
                                        "wildcard",
                                        Map.of(ch + "_wc", Map.of("value", "*" + escape(n) + "*"))),
                                2 * w[2] + w[3]));
        }
        Object ranked =
                clauses.isEmpty()
                        ? Map.of("match_none", Map.of())
                        : Map.of("dis_max", Map.of("queries", clauses, "tie_breaker", 0));
        return Map.of(
                "query",
                Map.of("bool", Map.of("filter", filters, "must", List.of(ranked))),
                "track_total_hits",
                true,
                "from",
                q.page() * q.size(),
                "size",
                q.size(),
                "timeout",
                "1500ms",
                "sort",
                List.of(Map.of("_score", "desc"), Map.of("type", "desc"), Map.of("entity", "asc")),
                "_source",
                List.of(
                        "entity",
                        "type",
                        "revision",
                        "release",
                        "digest",
                        "level",
                        "schema",
                        "rank_version",
                        "normalizer",
                        "topic"));
    }

    private static Map<String, Object> scored(Object filter, int boost) {
        return Map.of("constant_score", Map.of("filter", filter, "boost", boost));
    }

    static Candidates parse(JsonNode r, CatalogSearch q, String type, Manifest m) {
        require(
                r != null
                        && r.path("timed_out").isBoolean()
                        && !r.path("timed_out").asBoolean()
                        && r.path("_shards").path("failed").asInt(-1) == 0
                        && r.path("_shards").path("total").asInt(-1) == 1
                        && r.path("_shards").path("successful").asInt(-1) == 1
                        && !r.path("terminated_early").asBoolean(false));
        var hits = r.path("hits");
        var totalNode = hits.path("total");
        require(
                "eq".equals(totalNode.path("relation").asText())
                        && totalNode.path("value").isIntegralNumber());
        long total = totalNode.path("value").asLong(-1);
        long limit =
                type.equals("WORD")
                        ? m.words()
                        : type.equals("CHARACTER") ? m.characters() : m.words() + m.characters();
        require(
                total >= 0
                        && total <= limit
                        && hits.path("hits").isArray()
                        && hits.path("hits").size()
                                == Math.min(
                                        q.size(), Math.max(0, total - (long) q.page() * q.size())));
        List<Candidate> out = new ArrayList<>();
        var seen = new HashSet<String>();
        Candidate previous = null;
        for (var h : hits.path("hits")) {
            var s = h.path("_source");
            require(
                    m.index().equals(h.path("_index").asText())
                            && m.release().toString().equals(s.path("release").asText())
                            && m.level().toString().equals(s.path("level").asText())
                            && m.digest().equals(s.path("digest").asText())
                            && s.path("schema").asInt(-1) == 1
                            && s.path("rank_version").asInt(-1) == 1
                            && s.path("normalizer").asInt(-1) == 2);
            String kind = s.path("type").asText();
            require(
                    List.of("WORD", "CHARACTER").contains(kind)
                            && (type.equals("ALL") || type.equals(kind)));
            if (q.topicId() != null) {
                boolean found = false;
                for (var t : s.path("topic"))
                    if (q.topicId().toString().equals(t.asText())) found = true;
                require(found);
            }
            UUID id = UUID.fromString(s.path("entity").asText());
            int revision = s.path("revision").asInt(-1);
            double score = h.path("_score").asDouble(-1);
            int rank = (int) score;
            require(
                    revision > 0
                            && rank > 0
                            && rank <= 2001
                            && score == rank
                            && seen.add(kind + ":" + id)
                            && h.path("_id")
                                    .asText()
                                    .equals(
                                            "1:1:2:"
                                                    + m.release()
                                                    + ":"
                                                    + m.digest()
                                                    + ":"
                                                    + kind
                                                    + ":"
                                                    + id
                                                    + ":"
                                                    + revision));
            var candidate = new Candidate(kind, id, revision, rank);
            if (previous != null)
                require(
                        previous.rank() > rank
                                || (previous.rank() == rank
                                        && (previous.type().compareTo(kind) > 0
                                                || (previous.type().equals(kind)
                                                        && previous.id()
                                                                        .toString()
                                                                        .compareTo(id.toString())
                                                                < 0))));
            out.add(candidate);
            previous = candidate;
        }
        return new Candidates(List.copyOf(out), total);
    }

    private List<Hit> hydrate(CatalogSearch q, List<Candidate> candidates) {
        Map<String, Hit> byId = new HashMap<>();
        var oracle = DictionaryRanking.prepare(q.keyword());
        for (String kind : List.of("WORD", "CHARACTER")) {
            boolean character = kind.equals("CHARACTER");
            var expected = new HashMap<UUID, Candidate>();
            candidates.stream()
                    .filter(c -> kind.equals(c.type()))
                    .forEach(c -> expected.put(c.id(), c));
            if (expected.isEmpty()) continue;
            var filter = support.filter(q, character);
            List<Object> args = new ArrayList<>(filter.args());
            args.addAll(expected.keySet());
            String table = character ? "visible_catalog_characters" : "visible_catalog_words";
            String id = character ? "character_id" : "word_id";
            String sql =
                    "SELECT p.*"
                            + (character ? "" : ",v.version AS release_version,w.traditional")
                            + " FROM "
                            + table
                            + " p"
                            + (character
                                    ? ""
                                    : " JOIN visible_catalog_levels v ON v.release_id=p.release_id"
                                            + " JOIN word_revisions w ON w.word_id=p.word_id AND"
                                            + " w.revision_no=p.revision_no")
                            + filter.sql()
                            + " AND p."
                            + id
                            + " IN ("
                            + String.join(",", Collections.nCopies(expected.size(), "?"))
                            + ")";
            jdbc.query(
                    sql,
                    (r, i) -> {
                        Hit hit;
                        DictionaryRanking.Match match;
                        if (character) {
                            var c = support.character(r);
                            List<String> meanings = new ArrayList<>();
                            if (c.meaningVi() != null) meanings.add(c.meaningVi());
                            meanings.addAll(
                                    c.readings().stream()
                                            .map(Reading::meaningVi)
                                            .filter(java.util.Objects::nonNull)
                                            .toList());
                            var readings = c.readings().stream().map(Reading::pinyin).toList();
                            match = oracle.match(c.hanzi(), c.traditional(), readings, meanings);
                            hit =
                                    new Hit(
                                            new SearchItem(
                                                    kind,
                                                    c.id(),
                                                    c.releaseId(),
                                                    c.releaseVersion(),
                                                    c.revisionNo(),
                                                    c.levelId(),
                                                    c.hanzi(),
                                                    c.traditional(),
                                                    readings,
                                                    c.meaningVi(),
                                                    match.type()),
                                            null,
                                            c);
                        } else {
                            var w = word(r);
                            String traditional = optional(r.getString("traditional"));
                            match =
                                    oracle.match(
                                            w.hanzi(),
                                            traditional,
                                            List.of(w.pinyin()),
                                            w.meaningVi() == null
                                                    ? List.of()
                                                    : List.of(w.meaningVi()));
                            hit =
                                    new Hit(
                                            new SearchItem(
                                                    kind,
                                                    w.id(),
                                                    w.releaseId(),
                                                    w.releaseVersion(),
                                                    w.revisionNo(),
                                                    w.levelId(),
                                                    w.hanzi(),
                                                    traditional,
                                                    List.of(w.pinyin()),
                                                    w.meaningVi(),
                                                    match.type()),
                                            w,
                                            null);
                        }
                        var c = expected.get(hit.item().id());
                        require(
                                c != null
                                        && c.revision() == hit.item().revisionNo()
                                        && c.rank()
                                                == 2 * match.score() + (match.simplified() ? 1 : 0)
                                        && byId.putIfAbsent(kind + ":" + c.id(), hit) == null);
                        return hit;
                    },
                    args.toArray());
        }
        List<Hit> ordered = new ArrayList<>();
        for (var c : candidates) {
            var hit = byId.get(c.type() + ":" + c.id());
            require(hit != null);
            ordered.add(hit);
        }
        return List.copyOf(ordered);
    }

    private static void require(boolean condition) {
        if (!condition) throw new InvalidSearch();
    }

    private static final class InvalidSearch extends RuntimeException {}

    private static final class MissingIndex extends RuntimeException {}
}
