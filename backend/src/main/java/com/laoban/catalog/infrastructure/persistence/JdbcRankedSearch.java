package com.laoban.catalog.infrastructure.persistence;

import static com.laoban.catalog.infrastructure.persistence.CatalogReadSupport.optional;
import static com.laoban.catalog.infrastructure.persistence.CatalogReadSupport.word;

import com.laoban.catalog.application.model.CatalogDtos.CharacterSummary;
import com.laoban.catalog.application.model.CatalogDtos.Reading;
import com.laoban.catalog.application.model.CatalogDtos.SearchItem;
import com.laoban.catalog.application.model.CatalogDtos.Word;
import com.laoban.catalog.domain.CatalogException;
import com.laoban.catalog.domain.CatalogSearch;
import com.laoban.catalog.domain.DictionaryRanking;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** SQL-only candidate filtering, ranking, deduplication and pagination. */
final class JdbcRankedSearch {
    private final JdbcTemplate jdbc;
    private final CatalogReadSupport support;
    private final ManagedSearchPageCache pages;
    private final RankingSingleFlight flights = new RankingSingleFlight();

    private final ColdSearchAdmission coldAdmission;
    private final boolean earlyAdmission;
    private final int scopedWorkMemMiB;
    private final boolean scopedExistsGuard;
    private final boolean pageWindowEnabled;

    JdbcRankedSearch(JdbcTemplate jdbc, CatalogReadSupport support) {
        this(jdbc, support, 0);
    }

    JdbcRankedSearch(JdbcTemplate jdbc, CatalogReadSupport support, int maxColdInFlight) {
        this(jdbc, support, maxColdInFlight, false);
    }

    JdbcRankedSearch(
            JdbcTemplate jdbc,
            CatalogReadSupport support,
            int maxColdInFlight,
            boolean earlyAdmission) {
        this(jdbc, support, maxColdInFlight, earlyAdmission, 0, 0);
    }

    JdbcRankedSearch(
            JdbcTemplate jdbc,
            CatalogReadSupport support,
            int maxColdInFlight,
            boolean earlyAdmission,
            int waitMillis,
            int maxWaiters) {
        this(jdbc, support, maxColdInFlight, earlyAdmission, waitMillis, maxWaiters, 0);
    }

    JdbcRankedSearch(
            JdbcTemplate jdbc,
            CatalogReadSupport support,
            int maxColdInFlight,
            boolean earlyAdmission,
            int waitMillis,
            int maxWaiters,
            int scopedWorkMemMiB) {
        this(
                jdbc,
                support,
                maxColdInFlight,
                earlyAdmission,
                waitMillis,
                maxWaiters,
                scopedWorkMemMiB,
                false);
    }

    JdbcRankedSearch(
            JdbcTemplate jdbc,
            CatalogReadSupport support,
            int maxColdInFlight,
            boolean earlyAdmission,
            int waitMillis,
            int maxWaiters,
            int scopedWorkMemMiB,
            boolean scopedExistsGuard) {
        this(
                jdbc,
                support,
                maxColdInFlight,
                earlyAdmission,
                waitMillis,
                maxWaiters,
                scopedWorkMemMiB,
                scopedExistsGuard,
                false);
    }

    JdbcRankedSearch(
            JdbcTemplate jdbc,
            CatalogReadSupport support,
            int maxColdInFlight,
            boolean earlyAdmission,
            int waitMillis,
            int maxWaiters,
            int scopedWorkMemMiB,
            boolean scopedExistsGuard,
            boolean pageWindowEnabled) {
        this(
                jdbc,
                support,
                maxColdInFlight,
                earlyAdmission,
                waitMillis,
                maxWaiters,
                scopedWorkMemMiB,
                scopedExistsGuard,
                pageWindowEnabled,
                false);
    }

    JdbcRankedSearch(
            JdbcTemplate jdbc,
            CatalogReadSupport support,
            int maxColdInFlight,
            boolean earlyAdmission,
            int waitMillis,
            int maxWaiters,
            int scopedWorkMemMiB,
            boolean scopedExistsGuard,
            boolean pageWindowEnabled,
            boolean adaptiveCache) {
        this(
                jdbc,
                support,
                maxColdInFlight,
                earlyAdmission,
                waitMillis,
                maxWaiters,
                scopedWorkMemMiB,
                scopedExistsGuard,
                pageWindowEnabled,
                adaptiveCache,
                false);
    }

    JdbcRankedSearch(
            JdbcTemplate jdbc,
            CatalogReadSupport support,
            int maxColdInFlight,
            boolean earlyAdmission,
            int waitMillis,
            int maxWaiters,
            int scopedWorkMemMiB,
            boolean scopedExistsGuard,
            boolean pageWindowEnabled,
            boolean adaptiveCache,
            boolean fairAdmission) {
        if (adaptiveCache && !pageWindowEnabled) {
            throw new IllegalArgumentException("Adaptive cache requires page windows");
        }
        this.pages = new ManagedSearchPageCache(adaptiveCache);
        if (scopedWorkMemMiB != 0
                && ((scopedWorkMemMiB != 8 && scopedWorkMemMiB != 16)
                        || !earlyAdmission
                        || maxColdInFlight < 1
                        || maxColdInFlight > 4)) {
            throw new IllegalArgumentException("Invalid scoped SQL work memory policy");
        }
        if (waitMillis > 0 && !earlyAdmission) {
            throw new IllegalArgumentException("SQL cold wait requires early admission");
        }
        this.jdbc = jdbc;
        this.support = support;
        this.coldAdmission =
                new ColdSearchAdmission(maxColdInFlight, waitMillis, maxWaiters, fairAdmission);
        this.earlyAdmission = earlyAdmission;
        this.scopedWorkMemMiB = scopedWorkMemMiB;
        this.scopedExistsGuard = scopedExistsGuard;
        this.pageWindowEnabled = pageWindowEnabled;
    }

    <T> T withWindowFlight(CatalogSearch q, String type, java.util.function.Supplier<T> work) {
        if (!pageWindowEnabled || q.releaseId() != null || q.topicId() != null || q.size() != 20) {
            return work.get();
        }
        CatalogSearch window = windowQuery(q);
        if (pages.hasGlobalCandidate(window, type)) return work.get();
        return flights.execute(window, type, work);
    }

    /** Reserve before the SQL transaction only for likely cold unscoped requests. */
    <T> T withEarlyAdmission(CatalogSearch q, String type, Function<Boolean, T> work) {
        if (!earlyAdmission
                || !coldAdmission.enabled()
                || q.releaseId() != null
                || q.topicId() != null
                || pages.hasGlobalCandidate(windowQuery(q), type)) return work.apply(false);
        return coldAdmission.executeEarly(() -> work.apply(true));
    }

    record Hit(SearchItem item, Word word, CharacterSummary character) {}

    record RankedPage(List<Hit> items, long total) {
        RankedPage {
            items = List.copyOf(items);
        }
    }

    // Contains candidates are selected by an extension-free GIN n-gram index and
    // rechecked with literal strpos. Scope is materialized once per statement;
    // no persistent authorization cache. Reduce key matches per pinned revision before
    // joining membership; never aggregate across releases before visibility and topic checks.
    // rank_key = 2*score + simplified; preserves score-first, simplified-second ordering.
    // Positive scores uniquely identify their match label (HANZI shares labels across scripts).
    // Only these internal constants may generate SQL syntax. User needles are always bound.
    // The original global/topic query and adaptive branches share one ranking definition.
    private enum Channel {
        HANZI_SIMPLIFIED(1000, 800, 600, "HANZI", true),
        HANZI_TRADITIONAL(1000, 800, 600, "HANZI", false),
        PINYIN_PLAIN(900, 700, 550, "PINYIN_PLAIN", false),
        PINYIN_TONE(950, 750, 0, "PINYIN_TONE", false),
        VI(850, 650, 500, "VI", false);

        final int exact;
        final int prefix;
        final int contains;
        final String label;
        final boolean simplified;

        Channel(int exact, int prefix, int contains, String label, boolean simplified) {
            this.exact = exact;
            this.prefix = prefix;
            this.contains = contains;
            this.label = label;
            this.simplified = simplified;
        }

        String needleRow() {
            return "('"
                    + name()
                    + "',?::text,"
                    + exact
                    + ","
                    + prefix
                    + ","
                    + contains
                    + ",'"
                    + label
                    + "',"
                    + simplified
                    + ")";
        }

        String rankCase() {
            int tie = simplified ? 1 : 0;
            return "WHEN '"
                    + name()
                    + "' THEN CASE WHEN k.key_value=q.needle THEN "
                    + (2 * exact + tie)
                    + " WHEN starts_with(k.key_value,q.needle) THEN "
                    + (2 * prefix + tie)
                    + " ELSE "
                    + (2 * contains + tie)
                    + " END";
        }
    }

    private static final String RANKED_KEYS =
            "WITH needles(channel,needle,exact_score,prefix_score,contains_score,label,simplified)"
                    + " AS (\n"
                    + "VALUES "
                    + java.util.Arrays.stream(Channel.values())
                            .map(Channel::needleRow)
                            .collect(Collectors.joining(","))
                    + """
), search_needles AS MATERIALIZED (
    SELECT n.*,dictionary_search_query_grams(n.needle) AS grams
    FROM needles n WHERE n.needle<>''
), rank_labels AS (
    SELECT DISTINCT 2*r.score + n.simplified::integer AS rank_key,r.match_type
    FROM needles n CROSS JOIN LATERAL (VALUES
        (n.exact_score,n.label || '_EXACT'),
        (n.prefix_score,n.label || '_PREFIX'),
        (n.contains_score,CASE WHEN n.label='PINYIN_PLAIN' THEN 'PINYIN_CONTAINS'
                              ELSE n.label || '_CONTAINS' END)
    ) r(score,match_type)
    WHERE r.score>0
), eligible_releases AS MATERIALIZED (
    SELECT v.release_id,v.level_id,v.name AS level_name,v.sort_order AS level_order,
        v.version AS release_version,coalesce(s.kind='MANAGED',false) AS managed
    FROM visible_catalog_levels v
    LEFT JOIN catalog_release_seals s ON s.release_id=v.release_id
    WHERE true
""";

    private static final String MATCHED_KEYS =
            """
), matched AS (
    SELECT k.release_id,k.entity_type,k.entity_id,k.revision_no,
        max(2 * CASE WHEN k.key_value=n.needle THEN n.exact_score
                     WHEN starts_with(k.key_value,n.needle) THEN n.prefix_score
                     ELSE n.contains_score END + n.simplified::integer) AS rank_key
    FROM search_needles n JOIN dictionary_search_keys k ON k.channel=n.channel
    JOIN eligible_releases v ON v.release_id=k.release_id
    JOIN dictionary_search_projections projection ON projection.release_id=k.release_id
        AND projection.normalizer_version=k.normalizer_version
    WHERE k.normalizer_version=2
        AND k.grams @> n.grams
        AND strpos(k.key_value,n.needle)>0
        AND (n.contains_score>0 OR starts_with(k.key_value,n.needle))
""";

    // A finalized managed projection is append-only and its marker trigger validates
    // every key against the sealed, immutable membership and exact pinned revision.
    // For explicit release scope without a topic filter, exploit that invariant.
    // Legacy/demo membership is not sealed: retain the exact membership recheck.
    // The scoped projection joins the live visibility scope and marker once per query.
    private static final String SCOPED_MATCHED =
            """
), scoped_projection AS MATERIALIZED (
    SELECT v.release_id,v.level_id,v.level_order,v.managed
    FROM eligible_releases v
    JOIN dictionary_search_projections p ON p.release_id=v.release_id
        AND p.normalizer_version=2
    LEFT JOIN catalog_release_seals s ON s.release_id=v.release_id
    WHERE p.content_digest IS NOT DISTINCT FROM s.content_digest
        AND (NOT v.managed OR (p.word_count=s.word_count AND p.character_count=s.character_count))
), candidates AS (
""";

    private static final String SCOPED_BEST =
            """
), matched AS (
    SELECT entity_type,entity_id,revision_no,max(rank_key) AS rank_key
    FROM candidates
    GROUP BY entity_type,entity_id,revision_no
), best AS MATERIALIZED (
    SELECT m.* FROM matched m
    WHERE CASE WHEN (SELECT managed FROM scoped_projection) THEN true
        ELSE m.entity_type='WORD' AND EXISTS(
            SELECT 1 FROM release_words w WHERE w.release_id=(SELECT release_id FROM scoped_projection)
                AND w.word_id=m.entity_id AND w.revision_no=m.revision_no)
        END
), totals AS MATERIALIZED (
    SELECT count(*) AS total FROM best
""";

    private static final String SCOPED_FIRST_PAGE =
            """
), selected_page AS (
    SELECT * FROM best ORDER BY rank_key DESC,entity_type DESC,entity_id LIMIT ? OFFSET ?
""";

    // Exact total is calculated once. For a tail page, reverse the full ordering,
    // select the same slice with a smaller OFFSET, then restore order in PAGE_DATA.
    // An out-of-range page has zero rows but still returns its exact total.
    private static final String SCOPED_ADAPTIVE_PAGE =
            """
), requested AS (
    SELECT total,?::bigint AS page_size,?::bigint AS page_offset FROM totals
), page_bounds AS MATERIALIZED (
    SELECT *,greatest(0,total-page_offset-page_size) AS tail_offset,
        page_offset>greatest(0,total-page_offset-page_size) AS from_tail,
        least(page_size,greatest(0,total-page_offset)) AS actual_size
    FROM requested
), selected_page AS (
    (SELECT * FROM best WHERE (SELECT NOT from_tail AND actual_size>0 FROM page_bounds)
        ORDER BY rank_key DESC,entity_type DESC,entity_id
        LIMIT (SELECT actual_size FROM page_bounds) OFFSET (SELECT page_offset FROM page_bounds))
    UNION ALL
    (SELECT * FROM best WHERE (SELECT from_tail AND actual_size>0 FROM page_bounds)
        ORDER BY rank_key,entity_type,entity_id DESC
        LIMIT (SELECT actual_size FROM page_bounds) OFFSET (SELECT tail_offset FROM page_bounds))
""";

    private static final String SCOPED_CHOSEN =
            """
), chosen AS (
    SELECT p.*,v.release_id,v.level_id,v.level_order FROM selected_page p CROSS JOIN scoped_projection v
""";

    private String adaptiveCandidates(
            DictionaryRanking.QueryKeys keys, CatalogSearch query, String type, List<Object> args) {
        Map<String, List<Channel>> groups = new LinkedHashMap<>();
        String[] needles = {
            keys.hanzi(), keys.hanzi(), keys.plainPinyin(), keys.tonePinyin(), keys.vietnamese()
        };
        for (Channel channel : Channel.values()) {
            String needle = needles[channel.ordinal()];
            if (!needle.isEmpty()) {
                groups.computeIfAbsent(needle, ignored -> new ArrayList<>()).add(channel);
            }
        }
        List<String> branches = new ArrayList<>();
        for (var group : groups.entrySet()) {
            List<Channel> channels = group.getValue();
            String names =
                    channels.stream()
                            .map(c -> "'" + c.name() + "'")
                            .collect(Collectors.joining(","));
            String ranks =
                    channels.stream().map(Channel::rankCase).collect(Collectors.joining(" "));
            // Direct constant channel predicates and bound grams let PostgreSQL choose
            // an access path per distinct needle. Equal needles share a single scan.
            String branch =
                    "SELECT k.entity_type,k.entity_id,k.revision_no,CASE k.channel "
                            + ranks
                            + " END AS rank_key "
                            + """
FROM dictionary_search_keys k CROSS JOIN (VALUES (?::text)) q(needle)
WHERE k.normalizer_version=2 AND k.release_id=?
"""
                            // scoped_projection is already restricted to the same bound release ID.
                            // A boolean gate avoids a second, unknown-value equality estimate.
                            + (scopedExistsGuard
                                    ? " AND EXISTS(SELECT 1 FROM scoped_projection)"
                                    : " AND k.release_id=(SELECT release_id FROM"
                                            + " scoped_projection)")
                            + """
    AND k.grams @> dictionary_search_query_grams(q.needle)
    AND strpos(k.key_value,q.needle)>0
"""
                            + " AND k.channel IN ("
                            + names
                            + ")";
            args.add(group.getKey());
            args.add(query.releaseId());
            if (channels.contains(Channel.PINYIN_TONE)) {
                branch += " AND (k.channel<>'PINYIN_TONE' OR starts_with(k.key_value,q.needle))";
            }
            if (!type.equals("ALL")) {
                branch += " AND k.entity_type=?";
                args.add(type);
            }
            branches.add(branch);
        }
        return branches.isEmpty()
                ? "SELECT entity_type,entity_id,revision_no,0 AS rank_key FROM"
                        + " dictionary_search_keys WHERE false"
                : String.join(" UNION ALL ", branches);
    }

    private static final String RANKED_WORDS =
            """
SELECT m.*,v.level_id,v.level_order FROM matched m
JOIN eligible_releases v ON v.release_id=m.release_id
JOIN release_words p ON p.release_id=m.release_id AND p.word_id=m.entity_id
    AND p.revision_no=m.revision_no AND m.entity_type='WORD'
WHERE true
""";

    private static final String RANKED_CHARACTERS =
            """
SELECT m.*,v.level_id,v.level_order FROM matched m
JOIN eligible_releases v ON v.release_id=m.release_id AND v.managed
JOIN release_character_revisions p ON p.release_id=m.release_id AND p.character_id=m.entity_id
    AND p.character_revision_no=m.revision_no AND m.entity_type='CHARACTER'
WHERE true
""";

    // Within a single release the membership PK and match aggregation already guarantee
    // one row per entity. Across releases retain the original winner/tie ordering.
    private static final String TOPIC_SCOPED_BEST = "SELECT * FROM eligible";

    private static final String GLOBAL_BEST =
            """
SELECT DISTINCT ON (entity_type,entity_id) *
FROM eligible
ORDER BY entity_type,entity_id,rank_key DESC,level_order,level_id,release_id
""";

    private static final String RANKED_PAGE =
            """
), chosen AS (
    SELECT * FROM best
    ORDER BY rank_key DESC,entity_type DESC,level_order,level_id,entity_id
    LIMIT ? OFFSET ?
), totals AS (
    SELECT count(*) AS total FROM best
""";

    private static final String PAGE_DATA =
            """
), page_data AS (
    SELECT c.*,w.hanzi,w.pinyin,w.meaning_vi,v.level_name,v.release_version,
        w.traditional,NULL::jsonb AS readings,NULL::integer AS stroke_count,NULL::varchar AS radical
    FROM chosen c JOIN eligible_releases v ON v.release_id=c.release_id
    JOIN word_revisions w ON c.entity_type='WORD' AND w.word_id=c.entity_id AND w.revision_no=c.revision_no
    UNION ALL
    SELECT c.*,h.hanzi,NULL::text,r.meaning_vi,NULL::text,v.release_version,r.traditional,
        r.readings,r.stroke_count,r.radical
    FROM chosen c JOIN eligible_releases v ON v.release_id=c.release_id AND v.managed
    JOIN characters h ON c.entity_type='CHARACTER' AND h.id=c.entity_id
    JOIN character_revisions r ON r.character_id=c.entity_id AND r.revision_no=c.revision_no
)
SELECT totals.total,d.*,labels.match_type,d.entity_id AS word_id,d.entity_id AS character_id
FROM totals LEFT JOIN page_data d ON true
LEFT JOIN rank_labels labels ON labels.rank_key=d.rank_key
ORDER BY d.rank_key DESC,d.entity_type DESC,d.level_order,d.level_id,d.entity_id
""";

    private void requireSearchProjection(CatalogSearch q) {
        List<Object> args = new ArrayList<>();
        String scope = "";
        if (q.releaseId() != null) {
            scope += " AND v.release_id=?";
            args.add(q.releaseId());
        }
        if (q.levelId() != null) {
            scope += " AND v.level_id=?";
            args.add(q.levelId());
        }
        boolean missing =
                Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                """
SELECT EXISTS(SELECT 1 FROM visible_catalog_levels v
LEFT JOIN catalog_release_seals s ON s.release_id=v.release_id
LEFT JOIN dictionary_search_projections p ON p.release_id=v.release_id AND p.normalizer_version=2
WHERE (p.release_id IS NULL OR p.content_digest IS DISTINCT FROM s.content_digest
    OR (s.release_id IS NOT NULL AND (p.word_count<>s.word_count OR p.character_count<>s.character_count))
    OR (s.release_id IS NULL AND (p.word_count<>(SELECT count(*) FROM release_words w WHERE w.release_id=v.release_id)
        OR EXISTS(SELECT 1 FROM release_words w WHERE w.release_id=v.release_id AND NOT EXISTS(
            SELECT 1 FROM dictionary_search_keys k WHERE k.release_id=w.release_id
                AND k.normalizer_version=2 AND k.entity_type='WORD' AND k.channel='HANZI_SIMPLIFIED'
                AND k.entity_id=w.word_id AND k.revision_no=w.revision_no)))))
"""
                                        + scope
                                        + ")",
                                Boolean.class,
                                args.toArray()));
        if (missing) {
            throw new CatalogException(
                    CatalogException.Kind.UNAVAILABLE, "Dictionary search projection unavailable");
        }
    }

    RankedPage ranked(CatalogSearch q, String type, boolean reserved) {
        support.requireScope(q.releaseId());
        requireSearchProjection(q);
        // Only narrow global ranking in the same live repeatable-read snapshot.
        // A second visible release (even legacy) must keep cross-release deduplication.
        CatalogSearch effective = singletonScope(q);
        var cacheKey = cacheKey(effective, type);
        CatalogSearch rankedQuery = cacheKey == null ? effective : windowQuery(effective);
        boolean window = !rankedQuery.equals(effective);
        if (window) {
            cacheKey =
                    new ManagedSearchPageCache.Key(
                            rankedQuery,
                            type,
                            cacheKey.digest(),
                            cacheKey.levelName(),
                            cacheKey.version());
        }
        if (cacheKey != null) {
            var cached = pages.get(cacheKey);
            if (cached != null) {
                cacheMetric("hit");
                if (window) windowMetric("hit");
                return window ? windowSlice(effective, cached) : cached;
            }
            cacheMetric("miss");
        }
        // A stale scheduling hint still requires a real permit on a cache miss.
        // An early reservation is held across the transaction, not acquired twice.
        if (scopedWorkMemMiB != 0 && reserved && cacheKey != null && repeatableRead()) {
            // The early permit bounds concurrent tuning; the transaction ends before pool reuse.
            // The only interpolated value is an allowlisted integer from constructor validation.
            jdbc.execute("SET LOCAL work_mem = '" + scopedWorkMemMiB + "MB'");
            io.micrometer.core.instrument.Metrics.counter("laoban.dictionary.sql.work_mem_applied")
                    .increment();
        }
        var result =
                reserved
                        ? query(rankedQuery, type)
                        : coldAdmission.execute(() -> query(rankedQuery, type));
        if (window) windowMetric("load");
        if (cacheKey != null) pages.put(cacheKey, result);
        return window ? windowSlice(effective, result) : result;
    }

    private CatalogSearch windowQuery(CatalogSearch query) {
        if (!pageWindowEnabled || query.size() != 20 || query.topicId() != null) return query;
        return new CatalogSearch(
                query.keyword(), query.levelId(), null, query.page() / 5, 100, query.releaseId());
    }

    static RankedPage windowSlice(CatalogSearch query, RankedPage window) {
        int from = Math.min((query.page() % 5) * 20, window.items().size());
        int to = Math.min(from + 20, window.items().size());
        return new RankedPage(window.items().subList(from, to), window.total());
    }

    private static void windowMetric(String outcome) {
        io.micrometer.core.instrument.Metrics.counter(
                        "laoban.dictionary.sql.page_window", "outcome", outcome)
                .increment();
    }

    private static boolean repeatableRead() {
        return TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                && Objects.equals(
                        TransactionSynchronizationManager.getCurrentTransactionIsolationLevel(),
                        java.sql.Connection.TRANSACTION_REPEATABLE_READ);
    }

    private CatalogSearch singletonScope(CatalogSearch q) {
        if (q.releaseId() != null || q.topicId() != null || !repeatableRead()) return q;
        var releases =
                jdbc.query(
                        """
SELECT release_id FROM visible_catalog_levels
WHERE (?::uuid IS NULL OR level_id=?) LIMIT 2
""",
                        (row, n) -> row.getObject(1, UUID.class),
                        q.levelId(),
                        q.levelId());
        if (releases.size() != 1) return q;
        return new CatalogSearch(
                q.keyword(), q.levelId(), null, q.page(), q.size(), releases.getFirst());
    }

    private ManagedSearchPageCache.Key cacheKey(CatalogSearch q, String type) {
        // requireScope and requireSearchProjection ran in this same live snapshot;
        // singletonScope, if used, also reads current visibility in this snapshot.
        if (q.releaseId() == null || q.topicId() != null || !repeatableRead()) return null;
        return jdbc
                .query(
                        """
SELECT s.content_digest,v.name,v.version FROM visible_catalog_levels v
JOIN catalog_release_seals s ON s.release_id=v.release_id AND s.kind='MANAGED'
WHERE v.release_id=? AND (?::uuid IS NULL OR v.level_id=?)
""",
                        (r, i) ->
                                new ManagedSearchPageCache.Key(
                                        q, type, r.getString(1), r.getString(2), r.getString(3)),
                        q.releaseId(),
                        q.levelId(),
                        q.levelId())
                .stream()
                .findFirst()
                .orElse(null);
    }

    private static void cacheMetric(String outcome) {
        io.micrometer.core.instrument.Metrics.counter(
                        "laoban.dictionary.sql.page_cache", "outcome", outcome)
                .increment();
    }

    private RankedPage query(CatalogSearch q, String type) {
        var keys = DictionaryRanking.prepare(q.keyword()).keys();
        List<Object> args = new ArrayList<>();
        args.add(keys.hanzi());
        args.add(keys.hanzi());
        args.add(keys.plainPinyin());
        args.add(keys.tonePinyin());
        args.add(keys.vietnamese());
        StringBuilder releaseScope = new StringBuilder();
        if (q.releaseId() != null) {
            releaseScope.append(" AND v.release_id=?");
            args.add(q.releaseId());
        }
        if (q.levelId() != null) {
            releaseScope.append(" AND v.level_id=?");
            args.add(q.levelId());
        }
        if (q.releaseId() != null && q.topicId() == null) {
            String candidates = adaptiveCandidates(keys, q, type, args);
            args.add(q.size());
            args.add((long) q.page() * q.size());
            return execute(
                    RANKED_KEYS
                            + releaseScope
                            + SCOPED_MATCHED
                            + candidates
                            + SCOPED_BEST
                            + (q.page() == 0 ? SCOPED_FIRST_PAGE : SCOPED_ADAPTIVE_PAGE)
                            + SCOPED_CHOSEN
                            + PAGE_DATA,
                    args);
        }
        StringBuilder matchedScope = new StringBuilder();
        if (q.releaseId() != null) {
            matchedScope.append(" AND k.release_id=?");
            args.add(q.releaseId());
        }
        if (!type.equals("ALL")) {
            matchedScope.append(" AND k.entity_type=?");
            args.add(type);
        }
        List<String> branches = new ArrayList<>();
        if (!type.equals("CHARACTER")) {
            String branch = RANKED_WORDS;
            if (q.topicId() != null) {
                branch +=
                        """
 AND EXISTS(SELECT 1 FROM release_word_topics t WHERE t.release_id=p.release_id
     AND t.word_id=p.word_id AND t.topic_id=?)
""";
                args.add(q.topicId());
            }
            branches.add(branch);
        }
        if (!type.equals("WORD")) {
            String branch = RANKED_CHARACTERS;
            if (q.topicId() != null) {
                branch +=
                        """
 AND EXISTS(SELECT 1 FROM release_word_topics t JOIN release_words w
     ON w.release_id=t.release_id AND w.word_id=t.word_id
     JOIN word_character_links l ON l.word_id=w.word_id AND l.revision_no=w.revision_no
     WHERE t.release_id=p.release_id AND t.topic_id=? AND l.character_id=p.character_id
       AND l.character_revision_no=p.character_revision_no)
""";
                args.add(q.topicId());
            }
            branches.add(branch);
        }
        args.add(q.size());
        args.add((long) q.page() * q.size());
        String sql =
                RANKED_KEYS
                        + releaseScope
                        + MATCHED_KEYS
                        + matchedScope
                        + " GROUP BY k.release_id,k.entity_type,k.entity_id,k.revision_no"
                        + "), eligible AS ("
                        + String.join(" UNION ALL ", branches)
                        + "), best AS MATERIALIZED ("
                        + (q.releaseId() == null ? GLOBAL_BEST : TOPIC_SCOPED_BEST)
                        + RANKED_PAGE
                        + PAGE_DATA;
        return execute(sql, args);
    }

    private RankedPage execute(String sql, List<Object> args) {
        return Objects.requireNonNull(
                jdbc.query(
                        sql,
                        result -> {
                            List<Hit> items = new ArrayList<>();
                            long total = 0;
                            while (result.next()) {
                                total = result.getLong("total");
                                if (result.getString("entity_type") != null) {
                                    items.add(rankedHit(result));
                                }
                            }
                            return new RankedPage(items, total);
                        },
                        args.toArray()));
    }

    private Hit rankedHit(ResultSet row) throws SQLException {
        String type = row.getString("entity_type");
        String match = row.getString("match_type");
        if (type.equals("WORD")) {
            Word w = word(row);
            return new Hit(
                    new SearchItem(
                            type,
                            w.id(),
                            w.releaseId(),
                            w.releaseVersion(),
                            w.revisionNo(),
                            w.levelId(),
                            w.hanzi(),
                            optional(row.getString("traditional")),
                            List.of(w.pinyin()),
                            w.meaningVi(),
                            match),
                    w,
                    null);
        }
        CharacterSummary c = support.character(row);
        return new Hit(
                new SearchItem(
                        type,
                        c.id(),
                        c.releaseId(),
                        c.releaseVersion(),
                        c.revisionNo(),
                        c.levelId(),
                        c.hanzi(),
                        c.traditional(),
                        c.readings().stream().map(Reading::pinyin).toList(),
                        c.meaningVi(),
                        match),
                null,
                c);
    }
}
