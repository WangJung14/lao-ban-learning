package com.laoban.catalog;

import com.laoban.catalog.domain.DictionaryRanking;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/** Deterministic request plan and seed-derived reference for the opt-in R5 benchmark. */
final class MvpBenchmarkPlan {
    static final List<String> COLD =
            List.of("sequential", "random", "selective", "missing", "language");
    static final List<String> GROUPS =
            List.of("sequential", "random", "selective", "missing", "language", "warm", "detail");
    private static final List<String> MIX =
            List.of(
                    "sequential",
                    "random",
                    "selective",
                    "missing",
                    "language",
                    "sequential",
                    "random",
                    "selective",
                    "missing",
                    "language",
                    "sequential",
                    "random",
                    "selective",
                    "missing",
                    "language",
                    "sequential",
                    "random",
                    "selective",
                    "sequential",
                    "sequential");

    private MvpBenchmarkPlan() {}

    record Query(String group, String keyword, int page, int size, String detail) {
        String path(UUID release, UUID word, UUID character) {
            String scope = "releaseId=" + release;
            if (group.equals("detail")) {
                return "/api/v1/"
                        + (detail.equals("word") ? "words/" + word : "characters/" + character)
                        + "?"
                        + scope;
            }
            return "/api/v1/search?keyword="
                    + URLEncoder.encode(keyword, StandardCharsets.UTF_8)
                    + "&"
                    + scope
                    + "&type=ALL&page="
                    + page
                    + "&size="
                    + size;
        }
    }

    record Entity(String type, UUID id, String hanzi, String pinyin, String meaning) {}

    record Hit(Entity entity, DictionaryRanking.Match match) {}

    // PostgreSQL md5(...)::uuid does NOT set UUID version/variant bits.
    static UUID seedId(String type, int number) {
        try {
            byte[] bytes =
                    java.security.MessageDigest.getInstance("MD5")
                            .digest(
                                    ("r07-" + type + "-" + number)
                                            .getBytes(StandardCharsets.UTF_8));
            var buffer = java.nio.ByteBuffer.wrap(bytes);
            return new UUID(buffer.getLong(), buffer.getLong());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static String han(int number) {
        return Character.toString(19968 + number - 1);
    }

    static List<Entity> seedEntities() {
        var rows = new ArrayList<Entity>();
        for (int i = 1; i <= 504; i++) {
            boolean single = i <= 180;
            rows.add(
                    new Entity(
                            "WORD",
                            seedId("word", i),
                            han((i - 1) % 300 + 1) + (single ? "" : han((i - 1) / 300 + 1)),
                            single ? "ā" : "ā ā",
                            i == 1 ? "needleunique" : "common sample " + i));
        }
        for (int i = 1; i <= 300; i++) {
            rows.add(
                    new Entity("CHARACTER", seedId("char", i), han(i), "ā", "synthetic character"));
        }
        return List.copyOf(rows);
    }

    static List<Hit> rank(String keyword, List<Entity> rows) {
        var query = DictionaryRanking.prepare(keyword);
        return rows.stream()
                .map(
                        e ->
                                new Hit(
                                        e,
                                        query.match(
                                                e.hanzi(),
                                                null,
                                                List.of(e.pinyin()),
                                                List.of(e.meaning()))))
                .filter(h -> h.match().score() > 0)
                .sorted(
                        Comparator.comparingInt((Hit h) -> h.match().score())
                                .reversed()
                                .thenComparing(h -> !h.match().simplified())
                                .thenComparing(h -> h.entity().type(), Comparator.reverseOrder())
                                .thenComparing(h -> h.entity().id().toString()))
                .toList();
    }

    static List<Hit> page(List<Hit> hits, Query q) {
        int start = Math.min(hits.size(), q.page() * q.size());
        return hits.subList(start, Math.min(hits.size(), start + q.size()));
    }

    static int fullWaves(int clients) {
        if (clients == 5) return 240;
        if (clients == 10) return 120;
        throw new IllegalArgumentException("R5 supports exactly 5 or 10 clients");
    }

    static List<List<Query>> schedule(int clients, int waves, int round) {
        if (waves < 1 || waves > fullWaves(clients) || round < 1 || round > 3)
            throw new IllegalArgumentException("Invalid R5 workload bounds");
        int cold = waves * (clients - 2);
        var sequential = new ArrayList<Query>();
        for (int size = 20; size >= 1; size--) {
            for (int page = 0; page * size < 503; page++) {
                if (page == 0 && size == 20) continue; // protected warm request
                sequential.add(new Query("sequential", "common", page, size, ""));
            }
        }
        int sequentialCount = 0;
        for (int i = 0; i < cold; i++) {
            if (MIX.get(i % MIX.size()).equals("sequential")) sequentialCount++;
        }
        var randomPages = new ArrayList<>(sequential.subList(sequentialCount, sequential.size()));
        Collections.shuffle(randomPages, new Random(50503L + round));
        var waveRandom = new Random(505030L + round);
        var result = new ArrayList<List<Query>>();
        var offsets = new HashMap<String, Integer>();
        int ordinal = 0;
        for (int wave = 0; wave < waves; wave++) {
            var requests = new ArrayList<Query>();
            requests.add(new Query("warm", "common", 0, 20, ""));
            requests.add(new Query("detail", "", 0, 0, wave % 2 == 0 ? "word" : "character"));
            while (requests.size() < clients) {
                String group = MIX.get(ordinal++ % MIX.size());
                int index = offsets.merge(group, 1, Integer::sum) - 1;
                Query q =
                        switch (group) {
                            case "sequential" -> sequential.get(index);
                            case "random" -> {
                                Query p = randomPages.get(index);
                                yield new Query(group, p.keyword(), p.page(), p.size(), "");
                            }
                            case "selective" ->
                                    new Query(group, "common sample " + (100 + index), 0, 20, "");
                            case "missing" -> new Query(group, "r5absenttoken" + index, 0, 20, "");
                            case "language" -> language(index);
                            default -> throw new IllegalStateException(group);
                        };
                requests.add(q);
            }
            Collections.shuffle(requests, waveRandom);
            result.add(List.copyOf(requests));
        }
        return List.copyOf(result);
    }

    private static Query language(int i) {
        int n = i / 5;
        return switch (i % 5) {
            case 0 -> new Query("language", han(n + 1), 0, 20, "");
            case 1 -> new Query("language", "ā", n / 20, n % 20 + 1, "");
            case 2 -> new Query("language", "a1", n / 20, n % 20 + 1, "");
            case 3 -> new Query("language", "a", n / 20, n % 20 + 1, "");
            default -> new Query("language", "cómmòn sample " + (300 + n), 0, 20, "");
        };
    }

    static boolean routeVerified(
            String scenario,
            long esSuccess,
            long remoteFailures,
            long missingIndexes,
            long notReady,
            long successfulSearches) {
        return switch (scenario) {
            case "missing" -> esSuccess == 0 && missingIndexes > 0 && notReady > 0;
            case "transport", "slow" -> esSuccess == 0 && remoteFailures > 0 && missingIndexes == 0;
            case "healthy", "recovery" -> esSuccess == successfulSearches && esSuccess > 0;
            default -> false;
        };
    }

    record Sample(
            int wave,
            int slot,
            String group,
            int status,
            long nanos,
            String failure,
            long sqlExecutions,
            long sqlSelects) {}

    static Double p95(List<Long> nanos) {
        if (nanos.isEmpty()) return null;
        var sorted = nanos.stream().sorted().toList();
        return sorted.get((int) Math.ceil(sorted.size() * .95) - 1) / 1e6;
    }

    static Map<String, Object> metrics(List<Sample> rows, String group, boolean fault) {
        var success = rows.stream().filter(s -> s.status() == 200 && s.failure() == null).toList();
        long controlled =
                rows.stream().filter(s -> s.status() == 503 && s.failure() == null).count();
        long unexpected = rows.size() - success.size() - controlled;
        boolean protectedGroup = group.equals("warm") || group.equals("detail");
        double rate = rows.isEmpty() ? 1.0 : (double) controlled / rows.size();
        int budget = group.equals("warm") ? 200 : group.equals("detail") ? 150 : fault ? 1000 : 500;
        Double attemptP95 = p95(rows.stream().map(Sample::nanos).toList());
        Double successP95 = p95(success.stream().map(Sample::nanos).toList());
        var out = new LinkedHashMap<String, Object>();
        out.put("attempts", rows.size());
        out.put("successes", success.size());
        out.put("controlled503", controlled);
        out.put("unexpected", unexpected);
        out.put("controlled503Rate", rate);
        out.put("attemptP95Ms", attemptP95);
        out.put("successP95Ms", successP95);
        out.put("budgetMs", budget);
        out.put(
                "maxSqlExecutions",
                rows.stream().mapToLong(Sample::sqlExecutions).max().orElse(-1));
        out.put("maxSqlSelects", rows.stream().mapToLong(Sample::sqlSelects).max().orElse(-1));
        out.put(
                "passed",
                rows.size() >= 100
                        && unexpected == 0
                        && rate <= (fault && !protectedGroup ? .10 : 0)
                        && attemptP95 != null
                        && successP95 != null
                        && attemptP95 <= budget
                        && successP95 <= budget);
        return out;
    }
}
