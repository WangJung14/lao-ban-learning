package com.laoban.content.infrastructure.persistence;

import com.laoban.content.application.model.ContentPage;
import com.laoban.content.application.port.out.*;
import com.laoban.content.domain.*;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.*;
import java.util.*;

@Repository
public class JdbcLevelRepository implements LevelRepository, DraftRepository {
    private final JdbcTemplate jdbc;

    public JdbcLevelRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static final String SELECT =
            """
SELECT l.id,l.curriculum_id,l.code,l.archived,d.release_id,
  coalesce(d.name,s.name,l.name) AS name,coalesce(d.description,s.description,l.description) AS description,
  coalesce(d.sort_order,s.sort_order,l.sort_order) AS sort_order,coalesce(d.target_vocabulary_count,CASE WHEN d.release_id IS NULL THEN s.target_vocabulary_count END) AS target_vocabulary_count,
  coalesce(d.row_version,0) AS row_version,
  (SELECT count(*) FROM release_words rw WHERE rw.release_id=coalesce(d.release_id,
   (SELECT r.id FROM catalog_releases r WHERE r.level_id=l.id AND r.status='PUBLISHED'))) AS word_count
FROM levels l LEFT JOIN content_level_drafts d ON d.level_id=l.id AND d.closed_at IS NULL
LEFT JOIN catalog_releases active ON active.level_id=l.id AND active.status='PUBLISHED'
LEFT JOIN published_level_snapshots s ON s.release_id=active.id
""";

    private LevelDraft map(ResultSet r, int i) throws SQLException {
        return new LevelDraft(
                r.getObject("id", UUID.class),
                r.getObject("curriculum_id", UUID.class),
                r.getString("code"),
                r.getObject("release_id", UUID.class),
                r.getString("name"),
                r.getString("description"),
                r.getInt("sort_order"),
                r.getObject("target_vocabulary_count", Integer.class),
                r.getLong("word_count"),
                r.getLong("row_version"),
                r.getBoolean("archived"));
    }

    @Override
    public ContentPage<LevelDraft> list(UUID curriculumId, int page, int size) {
        return ContentPage.of(
                jdbc.query(
                        SELECT
                                + " WHERE l.curriculum_id=? ORDER BY l.sort_order,l.id LIMIT ?"
                                + " OFFSET ?",
                        this::map,
                        curriculumId,
                        size,
                        (long) page * size),
                page,
                size,
                jdbc.queryForObject(
                        "SELECT count(*) FROM levels WHERE curriculum_id=?",
                        Long.class,
                        curriculumId));
    }

    @Override
    public Optional<LevelDraft> findLevel(UUID id) {
        return jdbc.query(SELECT + " WHERE l.id=?", this::map, id).stream().findFirst();
    }

    @Override
    public Optional<LevelDraft> lockLevel(UUID id) {
        return jdbc.query(SELECT + " WHERE l.id=? FOR UPDATE OF l", this::map, id).stream()
                .findFirst();
    }

    @Override
    public boolean hasUnmanagedActiveRelease(UUID id) {
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        """
SELECT EXISTS(SELECT 1 FROM catalog_releases r
WHERE r.level_id=? AND r.status='PUBLISHED'
AND NOT EXISTS(SELECT 1 FROM catalog_release_seals s
    WHERE s.release_id=r.id AND s.kind='MANAGED'))
""",
                        Boolean.class,
                        id));
    }

    @Override
    public Optional<LevelDraft> find(UUID releaseId, boolean lock) {
        if (lock) {
            var rows =
                    jdbc.query(
                            "SELECT r.id FROM catalog_releases r JOIN content_level_drafts d ON"
                                + " d.release_id=r.id JOIN levels l ON l.id=d.level_id WHERE r.id=?"
                                + " AND r.status='DRAFT' AND d.closed_at IS NULL AND NOT l.archived"
                                + " FOR UPDATE OF r,d",
                            (r, i) -> r.getObject(1, UUID.class),
                            releaseId);
            if (rows.isEmpty()) return Optional.empty();
        }
        return jdbc
                .query(
                        SELECT
                                + " JOIN catalog_releases r ON r.id=d.release_id WHERE"
                                + " d.release_id=? AND r.status='DRAFT' AND d.closed_at IS NULL AND"
                                + " NOT l.archived",
                        this::map,
                        releaseId)
                .stream()
                .findFirst();
    }

    @Override
    public void insert(UUID id, UUID curriculumId, String code, LevelDraft.Details d) {
        try {
            jdbc.update(
                    "INSERT INTO levels(id,curriculum_id,code,name,description,sort_order) VALUES"
                            + " (?,?,?,?,?,?)",
                    id,
                    curriculumId,
                    code,
                    d.name(),
                    d.description(),
                    d.sortOrder());
        } catch (DuplicateKeyException e) {
            throw ContentException.conflict("Level code or order already exists");
        }
    }

    @Override
    public void createDraft(
            UUID id, UUID draft, String version, LevelDraft.Details d, boolean copyPublished) {
        try {
            jdbc.update(
                    "INSERT INTO catalog_releases(id,level_id,version,status) VALUES"
                            + " (?,?,?,'DRAFT')",
                    draft,
                    id,
                    version);
            jdbc.update(
                    "INSERT INTO"
                        + " content_level_drafts(release_id,level_id,name,description,sort_order,target_vocabulary_count)"
                        + " VALUES (?,?,?,?,?,?)",
                    draft,
                    id,
                    d.name(),
                    d.description(),
                    d.sortOrder(),
                    d.targetVocabularyCount());
        } catch (DuplicateKeyException e) {
            throw ContentException.conflict("Managed draft or release version already exists");
        }
        if (copyPublished) {
            jdbc.update(
                    """
INSERT INTO release_words(release_id,word_id,revision_no)
SELECT ?,rw.word_id,rw.revision_no FROM release_words rw JOIN catalog_releases r ON r.id=rw.release_id
WHERE r.level_id=? AND r.status='PUBLISHED'
""",
                    draft,
                    id);
            jdbc.update(
                    """
INSERT INTO content_topic_drafts(release_id,level_id,topic_id,code,name,name_zh,description,sort_order)
SELECT ?,t.level_id,t.topic_id,t.code,t.name,t.name_zh,t.description,t.sort_order
FROM published_topic_snapshots t JOIN catalog_releases r ON r.id=t.release_id
WHERE r.level_id=? AND r.status='PUBLISHED'
""",
                    draft,
                    id);
            jdbc.update(
                    """
INSERT INTO release_word_topics(release_id,level_id,word_id,topic_id)
SELECT ?,m.level_id,m.word_id,m.topic_id FROM release_word_topics m JOIN catalog_releases r ON r.id=m.release_id
WHERE r.level_id=? AND r.status='PUBLISHED'
""",
                    draft,
                    id);
        }
    }

    @Override
    public void updateDraft(UUID id, LevelDraft.Details d) {
        jdbc.update(
                "UPDATE content_level_drafts SET"
                    + " name=?,description=?,sort_order=?,target_vocabulary_count=?,row_version=row_version+1"
                    + " WHERE release_id=?",
                d.name(),
                d.description(),
                d.sortOrder(),
                d.targetVocabularyCount(),
                id);
    }

    @Override
    public void bump(UUID id) {
        jdbc.update(
                "UPDATE content_level_drafts SET row_version=row_version+1 WHERE release_id=?", id);
    }

    @Override
    public boolean hasReleaseHistory(UUID id) {
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "SELECT EXISTS(SELECT 1 FROM catalog_releases WHERE level_id=? AND"
                                + " status<>'DRAFT')",
                        Boolean.class,
                        id));
    }

    @Override
    public void archive(UUID id) {
        jdbc.update("UPDATE levels SET archived=true WHERE id=?", id);
    }
}
