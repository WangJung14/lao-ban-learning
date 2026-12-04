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

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** SQL-only candidate filtering, ranking, deduplication and pagination. */
final class JdbcRankedSearch {
    private final JdbcTemplate jdbc;
    private final CatalogReadSupport support;

    JdbcRankedSearch(JdbcTemplate jdbc, CatalogReadSupport support) {
        this.jdbc = jdbc;
        this.support = support;
    }

    record Hit(SearchItem item, Word word, CharacterSummary character) {}

    record RankedPage(List<Hit> items, long total) {}

    // Contains candidates are selected by an extension-free GIN n-gram index and
    // rechecked with literal strpos. Score, dedup and pagination stay in PostgreSQL.
    private static final String RANKED_KEYS =
            """
WITH needles(channel,needle,exact_score,prefix_score,contains_score,label,simplified) AS (
    VALUES ('HANZI_SIMPLIFIED',?::text,1000,800,600,'HANZI',true),
           ('HANZI_TRADITIONAL',?::text,1000,800,600,'HANZI',false),
           ('PINYIN_PLAIN',?::text,900,700,550,'PINYIN_PLAIN',false),
           ('PINYIN_TONE',?::text,950,750,0,'PINYIN_TONE',false),
           ('VI',?::text,850,650,500,'VI',false)
), matched AS (
    SELECT k.release_id,k.entity_type,k.entity_id,k.revision_no,n.simplified,
        CASE WHEN k.key_value=n.needle THEN n.exact_score
             WHEN starts_with(k.key_value,n.needle) THEN n.prefix_score
             ELSE n.contains_score END AS score,
        CASE WHEN k.key_value=n.needle THEN n.label || '_EXACT'
             WHEN starts_with(k.key_value,n.needle) THEN n.label || '_PREFIX'
             WHEN n.label='PINYIN_PLAIN' THEN 'PINYIN_CONTAINS'
             ELSE n.label || '_CONTAINS' END AS match_type
    FROM needles n JOIN dictionary_search_keys k ON k.channel=n.channel
    JOIN visible_catalog_levels v ON v.release_id=k.release_id
    JOIN dictionary_search_projections projection ON projection.release_id=k.release_id
        AND projection.normalizer_version=k.normalizer_version
    WHERE n.needle<>'' AND k.normalizer_version=2
        AND k.grams @> dictionary_search_grams(n.needle)
        AND strpos(k.key_value,n.needle)>0
        AND (n.contains_score>0 OR starts_with(k.key_value,n.needle))
""";

    private static final String RANKED_WORDS =
            """
SELECT m.*,p.level_id,p.level_order FROM matched m
JOIN visible_catalog_words p ON p.release_id=m.release_id AND p.word_id=m.entity_id
    AND p.revision_no=m.revision_no AND m.entity_type='WORD'
""";

    private static final String RANKED_CHARACTERS =
            """
SELECT m.*,p.level_id,p.level_order FROM matched m
JOIN visible_catalog_characters p ON p.release_id=m.release_id AND p.character_id=m.entity_id
    AND p.revision_no=m.revision_no AND m.entity_type='CHARACTER'
""";

    private static final String RANKED_PAGE =
            """
), best AS (
    SELECT DISTINCT ON (entity_type,entity_id) *
    FROM eligible
    ORDER BY entity_type,entity_id,score DESC,simplified DESC,level_order,level_id,release_id
), chosen AS (
    SELECT * FROM best
    ORDER BY score DESC,simplified DESC,entity_type DESC,level_order,level_id,entity_id
    LIMIT ? OFFSET ?
), totals AS (
    SELECT count(*) AS total FROM best
), page_data AS (
    SELECT c.*,p.hanzi,p.pinyin,p.meaning_vi,p.level_name,v.version AS release_version,
        w.traditional,NULL::jsonb AS readings,NULL::integer AS stroke_count,NULL::varchar AS radical
    FROM chosen c JOIN visible_catalog_words p
        ON c.entity_type='WORD' AND p.release_id=c.release_id AND p.word_id=c.entity_id AND p.revision_no=c.revision_no
    JOIN visible_catalog_levels v ON v.release_id=p.release_id
    JOIN word_revisions w ON w.word_id=p.word_id AND w.revision_no=p.revision_no
    UNION ALL
    SELECT c.*,p.hanzi,NULL::text,p.meaning_vi,NULL::text,p.release_version,p.traditional,
        p.readings,p.stroke_count,p.radical
    FROM chosen c JOIN visible_catalog_characters p
        ON c.entity_type='CHARACTER' AND p.release_id=c.release_id AND p.character_id=c.entity_id AND p.revision_no=c.revision_no
)
SELECT totals.total,d.*,d.entity_id AS word_id,d.entity_id AS character_id
FROM totals LEFT JOIN page_data d ON true
ORDER BY d.score DESC,d.simplified DESC,d.entity_type DESC,d.level_order,d.level_id,d.entity_id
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

    RankedPage ranked(CatalogSearch q, String type) {
        support.requireScope(q.releaseId());
        requireSearchProjection(q);
        var keys = DictionaryRanking.prepare(q.keyword()).keys();
        List<Object> args = new ArrayList<>();
        args.add(keys.hanzi());
        args.add(keys.hanzi());
        args.add(keys.plainPinyin());
        args.add(keys.tonePinyin());
        args.add(keys.vietnamese());
        StringBuilder matchedScope = new StringBuilder();
        if (q.releaseId() != null) {
            matchedScope.append(" AND k.release_id=?");
            args.add(q.releaseId());
        }
        if (q.levelId() != null) {
            matchedScope.append(" AND v.level_id=?");
            args.add(q.levelId());
        }
        if (!type.equals("ALL")) {
            matchedScope.append(" AND k.entity_type=?");
            args.add(type);
        }
        List<String> branches = new ArrayList<>();
        if (!type.equals("CHARACTER")) {
            var filter = support.filter(q, false);
            branches.add(RANKED_WORDS + filter.sql());
            args.addAll(filter.args());
        }
        if (!type.equals("WORD")) {
            var filter = support.filter(q, true);
            branches.add(RANKED_CHARACTERS + filter.sql());
            args.addAll(filter.args());
        }
        args.add(q.size());
        args.add((long) q.page() * q.size());
        String sql =
                RANKED_KEYS
                        + matchedScope
                        + "), eligible AS ("
                        + String.join(" UNION ALL ", branches)
                        + RANKED_PAGE;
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
