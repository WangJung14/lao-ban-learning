package com.laoban.learning.infrastructure.persistence;

import com.laoban.learning.application.model.LearningTargetDtos.CatalogWordRevisionSnapshot;
import com.laoban.learning.application.model.LearningTargetDtos.TargetRevisionView;
import com.laoban.learning.application.port.out.LearningTargetRepository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcLearningTargetRepository implements LearningTargetRepository {
    private final JdbcTemplate jdbc;

    public JdbcLearningTargetRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<CatalogWordRevisionSnapshot> findCatalogWordRevision(
            UUID wordId, int wordRevisionNo) {
        List<CatalogWordRevisionSnapshot> rows =
                jdbc.query(
                        """
                        SELECT word_id, revision_no, hanzi, pinyin, meaning_vi
                        FROM word_revisions
                        WHERE word_id = ? AND revision_no = ?
                        """,
                        (rs, rowNum) ->
                                new CatalogWordRevisionSnapshot(
                                        rs.getObject("word_id", UUID.class),
                                        rs.getInt("revision_no"),
                                        rs.getString("hanzi"),
                                        rs.getString("pinyin"),
                                        rs.getString("meaning_vi")),
                        wordId,
                        wordRevisionNo);
        return rows.stream().findFirst();
    }

    @Override
    public boolean existsPrimaryTargetForWord(UUID wordId) {
        Integer count =
                jdbc.queryForObject(
                        "SELECT count(*) FROM learning_targets WHERE word_id = ? AND is_primary",
                        Integer.class,
                        wordId);
        return count != null && count > 0;
    }

    @Override
    public boolean existsTargetCodeForWord(UUID wordId, String targetCode) {
        Integer count =
                jdbc.queryForObject(
                        "SELECT count(*) FROM learning_targets WHERE word_id = ? AND target_code = ?",
                        Integer.class,
                        wordId,
                        targetCode);
        return count != null && count > 0;
    }

    @Override
    public Optional<UUID> findTargetWordId(UUID targetId) {
        List<UUID> rows =
                jdbc.query(
                        "SELECT word_id FROM learning_targets WHERE id = ?",
                        (rs, rowNum) -> rs.getObject("word_id", UUID.class),
                        targetId);
        return rows.stream().findFirst();
    }

    @Override
    public int nextTargetRevisionNo(UUID targetId) {
        Integer maxRev =
                jdbc.queryForObject(
                        "SELECT COALESCE(MAX(revision_no), 0) FROM learning_target_revisions WHERE target_id = ?",
                        Integer.class,
                        targetId);
        return (maxRev == null ? 0 : maxRev) + 1;
    }

    @Override
    public void insertTarget(
            UUID targetId, UUID wordId, String targetCode, boolean primary, UUID createdBy) {
        jdbc.update(
                """
                INSERT INTO learning_targets(id, word_id, target_code, is_primary, created_by)
                VALUES (?, ?, ?, ?, ?)
                """,
                targetId,
                wordId,
                targetCode,
                primary,
                createdBy);
    }

    @Override
    public void insertTargetRevision(
            UUID targetId,
            int revisionNo,
            UUID wordId,
            int wordRevisionNo,
            String senseGlossVi,
            String canonicalReading,
            String contextNote,
            String provenanceRef,
            String semanticDigest,
            UUID createdBy) {
        jdbc.update(
                """
                INSERT INTO learning_target_revisions(
                    target_id, revision_no, word_id, word_revision_no,
                    sense_gloss_vi, canonical_reading, context_note,
                    provenance_ref, semantic_digest, created_by
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                targetId,
                revisionNo,
                wordId,
                wordRevisionNo,
                senseGlossVi,
                canonicalReading,
                contextNote,
                provenanceRef,
                semanticDigest,
                createdBy);
    }

    @Override
    public Optional<TargetRevisionView> findRevision(UUID targetId, int revisionNo) {
        List<TargetRevisionView> rows =
                jdbc.query(
                        """
                        SELECT r.target_id, r.revision_no, r.word_id, r.word_revision_no,
                               t.target_code, t.is_primary, r.sense_gloss_vi,
                               r.canonical_reading, r.context_note, r.provenance_ref,
                               r.semantic_digest, w.hanzi, w.pinyin, w.meaning_vi,
                               r.created_by, r.created_at
                        FROM learning_target_revisions r
                        JOIN learning_targets t ON t.id = r.target_id
                        JOIN word_revisions w
                          ON w.word_id = r.word_id AND w.revision_no = r.word_revision_no
                        WHERE r.target_id = ? AND r.revision_no = ?
                        """,
                        this::mapRow,
                        targetId,
                        revisionNo);
        return rows.stream().findFirst();
    }

    private TargetRevisionView mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new TargetRevisionView(
                rs.getObject("target_id", UUID.class),
                rs.getInt("revision_no"),
                rs.getObject("word_id", UUID.class),
                rs.getInt("word_revision_no"),
                rs.getString("target_code"),
                rs.getBoolean("is_primary"),
                rs.getString("sense_gloss_vi"),
                rs.getString("canonical_reading"),
                rs.getString("context_note"),
                rs.getString("provenance_ref"),
                rs.getString("semantic_digest"),
                rs.getString("hanzi"),
                rs.getString("pinyin"),
                rs.getString("meaning_vi"),
                rs.getObject("created_by", UUID.class),
                rs.getTimestamp("created_at").toInstant());
    }
}
