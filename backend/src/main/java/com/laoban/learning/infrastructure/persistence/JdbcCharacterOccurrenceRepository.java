package com.laoban.learning.infrastructure.persistence;

import com.laoban.learning.application.model.CharacterOccurrenceDtos.CharacterOccurrenceView;
import com.laoban.learning.application.model.CharacterOccurrenceDtos.CharacterRevisionSnapshot;
import com.laoban.learning.application.model.CharacterOccurrenceDtos.StrokeAssetSnapshot;
import com.laoban.learning.application.port.out.CharacterOccurrenceRepository;
import com.laoban.learning.domain.CharacterStrokeDomainRules.StrokeEligibilityStatus;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcCharacterOccurrenceRepository implements CharacterOccurrenceRepository {
    private final JdbcTemplate jdbc;

    public JdbcCharacterOccurrenceRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<String> findWordRevisionHanzi(UUID wordId, int wordRevisionNo) {
        List<String> rows =
                jdbc.query(
                        "SELECT hanzi FROM word_revisions WHERE word_id = ? AND revision_no = ?",
                        (rs, rowNum) -> rs.getString("hanzi"),
                        wordId,
                        wordRevisionNo);
        return rows.stream().findFirst();
    }

    @Override
    public Optional<CharacterRevisionSnapshot> findCharacterRevision(
            UUID characterId, int characterRevisionNo) {
        List<CharacterRevisionSnapshot> rows =
                jdbc.query(
                        """
                        SELECT cr.character_id, cr.revision_no, c.hanzi, cr.stroke_count
                        FROM character_revisions cr
                        JOIN characters c ON c.id = cr.character_id
                        WHERE cr.character_id = ? AND cr.revision_no = ?
                        """,
                        (rs, rowNum) ->
                                new CharacterRevisionSnapshot(
                                        rs.getObject("character_id", UUID.class),
                                        rs.getInt("revision_no"),
                                        rs.getString("hanzi"),
                                        rs.getObject("stroke_count", Integer.class)),
                        characterId,
                        characterRevisionNo);
        return rows.stream().findFirst();
    }

    @Override
    public Optional<StrokeAssetSnapshot> findStrokeAsset(UUID assetId) {
        List<StrokeAssetSnapshot> rows =
                jdbc.query(
                        """
                        SELECT id, media_type, status, review_status, rights_status
                        FROM media_assets
                        WHERE id = ?
                        """,
                        (rs, rowNum) ->
                                new StrokeAssetSnapshot(
                                        rs.getObject("id", UUID.class),
                                        rs.getString("media_type"),
                                        rs.getString("status"),
                                        rs.getString("review_status"),
                                        rs.getString("rights_status")),
                        assetId);
        return rows.stream().findFirst();
    }

    @Override
    public void insertOccurrence(
            UUID wordId,
            int wordRevisionNo,
            int codepointPosition,
            UUID characterId,
            int characterRevisionNo,
            UUID strokeAssetId,
            Integer declaredStrokeCount,
            StrokeEligibilityStatus eligibilityStatus,
            String blockingReason,
            UUID createdBy) {
        jdbc.update(
                """
                INSERT INTO learning_character_occurrences(
                    word_id, word_revision_no, codepoint_position,
                    character_id, character_revision_no,
                    stroke_asset_id, stroke_media_type, declared_stroke_count,
                    eligibility_status, blocking_reason, created_by
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                wordId,
                wordRevisionNo,
                codepointPosition,
                characterId,
                characterRevisionNo,
                strokeAssetId,
                strokeAssetId == null ? null : "STROKE_DATA",
                declaredStrokeCount,
                eligibilityStatus.name(),
                blockingReason,
                createdBy);
    }

    @Override
    public List<CharacterOccurrenceView> findOccurrences(UUID wordId, int wordRevisionNo) {
        return jdbc.query(
                """
                SELECT o.word_id, o.word_revision_no, o.codepoint_position,
                       o.character_id, o.character_revision_no, c.hanzi,
                       o.stroke_asset_id, o.declared_stroke_count,
                       o.eligibility_status, o.blocking_reason,
                       o.created_by, o.created_at
                FROM learning_character_occurrences o
                JOIN characters c ON c.id = o.character_id
                WHERE o.word_id = ? AND o.word_revision_no = ?
                ORDER BY o.codepoint_position ASC
                """,
                (rs, rowNum) ->
                        new CharacterOccurrenceView(
                                rs.getObject("word_id", UUID.class),
                                rs.getInt("word_revision_no"),
                                rs.getInt("codepoint_position"),
                                rs.getObject("character_id", UUID.class),
                                rs.getInt("character_revision_no"),
                                rs.getString("hanzi"),
                                rs.getObject("stroke_asset_id", UUID.class),
                                rs.getObject("declared_stroke_count", Integer.class),
                                StrokeEligibilityStatus.valueOf(rs.getString("eligibility_status")),
                                rs.getString("blocking_reason"),
                                rs.getObject("created_by", UUID.class),
                                rs.getTimestamp("created_at").toInstant()),
                wordId,
                wordRevisionNo);
    }
}
