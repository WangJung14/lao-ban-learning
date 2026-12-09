package com.laoban.catalog.infrastructure.persistence;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.catalog.application.model.CatalogDtos.CharacterSummary;
import com.laoban.catalog.application.model.CatalogDtos.MediaDescriptor;
import com.laoban.catalog.application.model.CatalogDtos.Reading;
import com.laoban.catalog.application.model.CatalogDtos.Word;
import com.laoban.catalog.domain.CatalogException;
import com.laoban.catalog.domain.CatalogSearch;

import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** Common visibility, row mapping and revision-pinned media reads for catalog adapters. */
final class CatalogReadSupport {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    CatalogReadSupport(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    static UUID id(ResultSet r, String col) throws SQLException {
        return r.getObject(col, UUID.class);
    }

    static String optional(String value) {
        return value == null || value.isEmpty() ? null : value;
    }

    void requireScope(UUID release) {
        if (release != null
                && !Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "SELECT EXISTS(SELECT 1 FROM visible_catalog_levels WHERE"
                                        + " release_id=?)",
                                Boolean.class,
                                release)))
            throw new CatalogException(
                    CatalogException.Kind.NOT_FOUND, "Published release not found");
    }

    record Filter(String sql, List<Object> args) {}

    Filter filter(CatalogSearch query, boolean character) {
        StringBuilder sql = new StringBuilder(" WHERE true");
        List<Object> args = new ArrayList<>();
        if (query.releaseId() != null) {
            sql.append(" AND p.release_id=?");
            args.add(query.releaseId());
        }
        if (query.levelId() != null) {
            sql.append(" AND p.level_id=?");
            args.add(query.levelId());
        }
        if (query.topicId() != null) {
            sql.append(" ");
            sql.append(
                    character
                            ? """
AND EXISTS(SELECT 1 FROM release_word_topics m JOIN release_words w
    ON w.release_id=m.release_id AND w.word_id=m.word_id
    JOIN word_character_links l ON l.word_id=w.word_id AND l.revision_no=w.revision_no
    WHERE m.release_id=p.release_id AND m.topic_id=? AND l.character_id=p.character_id
    AND l.character_revision_no=p.revision_no)
"""
                            : " AND EXISTS(SELECT 1 FROM release_word_topics m WHERE"
                                    + " m.release_id=p.release_id AND m.word_id=p.word_id AND"
                                    + " m.topic_id=?)");
            args.add(query.topicId());
        }
        return new Filter(sql.toString(), args);
    }

    static Word word(ResultSet r) throws SQLException {
        return new Word(
                id(r, "word_id"),
                r.getString("hanzi"),
                r.getString("pinyin"),
                r.getString("meaning_vi"),
                id(r, "level_id"),
                r.getString("level_name"),
                id(r, "release_id"),
                r.getString("release_version"),
                r.getInt("revision_no"));
    }

    private List<Reading> readings(String raw) {
        try {
            return List.copyOf(json.readValue(raw, new TypeReference<List<Reading>>() {}));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Invalid stored readings", e);
        }
    }

    CharacterSummary character(ResultSet r) throws SQLException {
        return new CharacterSummary(
                id(r, "character_id"),
                id(r, "release_id"),
                r.getString("release_version"),
                r.getInt("revision_no"),
                id(r, "level_id"),
                r.getString("hanzi"),
                optional(r.getString("traditional")),
                readings(r.getString("readings")),
                r.getString("meaning_vi"),
                r.getObject("stroke_count", Integer.class),
                r.getString("radical"));
    }

    List<MediaDescriptor> media(UUID release, String type, UUID entity, int rev) {
        return jdbc.query(
                """
                SELECT m.*,a.source_type,o.format,o.sha256,o.size_bytes FROM visible_catalog_media m
                JOIN media_assets a ON a.id=m.asset_id JOIN media_objects o ON o.id=a.object_id
                WHERE m.release_id=? AND m.entity_type=? AND m.entity_id=? AND m.revision_no=?
                ORDER BY m.media_type,m.is_default DESC,m.position,m.reading,m.asset_id
                """,
                (r, i) ->
                        new MediaDescriptor(
                                id(r, "asset_id"),
                                r.getString("format"),
                                r.getString("sha256"),
                                r.getLong("size_bytes"),
                                r.getString("source_type"),
                                "/api/v1/media/" + id(r, "asset_id") + "/content",
                                r.getString("reading"),
                                r.getString("locale"),
                                r.getBoolean("is_default"),
                                r.getObject("position", Integer.class),
                                r.getString("alt_text"),
                                r.getString("stroke_version")),
                release,
                type,
                entity,
                rev);
    }

    static Object[] append(List<Object> args, Object... more) {
        args.addAll(Arrays.asList(more));
        return args.toArray();
    }
}
