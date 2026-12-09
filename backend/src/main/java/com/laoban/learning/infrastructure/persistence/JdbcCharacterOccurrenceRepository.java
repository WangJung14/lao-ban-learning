package com.laoban.learning.infrastructure.persistence;

import com.laoban.learning.application.model.CharacterOccurrenceDtos.AssociatedStrokeAssetSnapshot;
import com.laoban.learning.application.model.CharacterOccurrenceDtos.CharacterRevisionSnapshot;
import com.laoban.learning.application.model.CharacterOccurrenceDtos.StoredOccurrenceRow;
import com.laoban.learning.application.model.CharacterOccurrenceDtos.WordCharacterLinkSnapshot;
import com.laoban.learning.application.port.out.CharacterOccurrenceRepository;
import com.laoban.learning.domain.CharacterStrokeDomainRules.StrokeEligibilityStatus;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Types;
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
                        (rs, i) -> rs.getString("hanzi"),
                        wordId,
                        wordRevisionNo);
        return rows.stream().findFirst();
    }

    @Override
    public List<WordCharacterLinkSnapshot> findWordCharacterLinks(UUID wordId, int wordRevisionNo) {
        return jdbc.query(
                """
                SELECT position, character_id, character_revision_no, reading
                FROM word_character_links
                WHERE word_id = ? AND revision_no = ?
                ORDER BY position
                """,
                (rs, i) ->
                        new WordCharacterLinkSnapshot(
                                rs.getInt("position"),
                                rs.getObject("character_id", UUID.class),
                                rs.getInt("character_revision_no"),
                                rs.getString("reading")),
                wordId,
                wordRevisionNo);
    }

    @Override
    public Optional<CharacterRevisionSnapshot> findCharacterRevision(
            UUID characterId, int revisionNo) {
        List<CharacterRevisionSnapshot> rows =
                jdbc.query(
                        """
                        SELECT cr.character_id, cr.revision_no, c.hanzi, cr.stroke_count
                        FROM character_revisions cr
                        JOIN characters c ON c.id = cr.character_id
                        WHERE cr.character_id = ? AND cr.revision_no = ?
                        """,
                        (rs, i) -> {
                            int count = rs.getInt("stroke_count");
                            Integer nullableCount = rs.wasNull() ? null : count;
                            return new CharacterRevisionSnapshot(
                                    rs.getObject("character_id", UUID.class),
                                    rs.getInt("revision_no"),
                                    rs.getString("hanzi"),
                                    nullableCount);
                        },
                        characterId,
                        revisionNo);
        return rows.stream().findFirst();
    }

    @Override
    public Optional<AssociatedStrokeAssetSnapshot> findCharacterRevisionStrokeAsset(
            UUID characterId, int characterRevisionNo, UUID strokeAssetId) {
        List<AssociatedStrokeAssetSnapshot> rows =
                jdbc.query(
                        """
                        SELECT ma.id, ma.media_type, ma.status, ma.review_status, ma.rights_status,
                               mo.sha256, mo.size_bytes, mo.storage_key
                        FROM character_revision_media crm
                        JOIN media_assets ma ON ma.id = crm.asset_id AND ma.media_type = crm.media_type
                        JOIN media_objects mo ON mo.id = ma.object_id
                        WHERE crm.character_id = ? AND crm.revision_no = ?
                          AND crm.asset_id = ? AND crm.media_type = 'STROKE_DATA'
                        """,
                        (rs, i) ->
                                new AssociatedStrokeAssetSnapshot(
                                        rs.getObject("id", UUID.class),
                                        rs.getString("media_type"),
                                        rs.getString("status"),
                                        rs.getString("review_status"),
                                        rs.getString("rights_status"),
                                        rs.getString("sha256"),
                                        rs.getLong("size_bytes"),
                                        rs.getString("storage_key")),
                        characterId,
                        characterRevisionNo,
                        strokeAssetId);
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
            StrokeEligibilityStatus snapshotStatus,
            String blockingReason,
            String snapshotAssetStatus,
            String snapshotReviewStatus,
            String snapshotRightsStatus,
            String verificationEvidenceRef,
            UUID actorId) {
        String mediaType = strokeAssetId == null ? null : "STROKE_DATA";
        jdbc.update(
                """
                INSERT INTO learning_character_occurrences(
                    word_id, word_revision_no, codepoint_position,
                    character_id, character_revision_no,
                    stroke_asset_id, stroke_media_type, declared_stroke_count,
                    eligibility_status, blocking_reason,
                    snapshot_asset_status, snapshot_review_status, snapshot_rights_status,
                    verification_evidence_ref, created_by
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                new Object[] {
                    wordId,
                    wordRevisionNo,
                    codepointPosition,
                    characterId,
                    characterRevisionNo,
                    strokeAssetId,
                    mediaType,
                    declaredStrokeCount,
                    snapshotStatus.name(),
                    blockingReason,
                    snapshotAssetStatus,
                    snapshotReviewStatus,
                    snapshotRightsStatus,
                    verificationEvidenceRef == null ? "" : verificationEvidenceRef,
                    actorId
                },
                new int[] {
                    Types.OTHER,
                    Types.INTEGER,
                    Types.INTEGER,
                    Types.OTHER,
                    Types.INTEGER,
                    Types.OTHER,
                    Types.VARCHAR,
                    Types.INTEGER,
                    Types.VARCHAR,
                    Types.VARCHAR,
                    Types.VARCHAR,
                    Types.VARCHAR,
                    Types.VARCHAR,
                    Types.VARCHAR,
                    Types.OTHER
                });
    }

    @Override
    public List<StoredOccurrenceRow> findOccurrenceRows(UUID wordId, int wordRevisionNo) {
        return jdbc.query(
                """
                SELECT o.word_id, o.word_revision_no, o.codepoint_position,
                       o.character_id, o.character_revision_no,
                       o.stroke_asset_id, o.declared_stroke_count,
                       o.eligibility_status, o.blocking_reason, o.verification_evidence_ref,
                       ma.status AS live_status, ma.review_status AS live_review_status,
                       ma.rights_status AS live_rights_status,
                       mo.sha256 AS live_sha256, mo.size_bytes AS live_size_bytes,
                       mo.storage_key AS live_storage_key,
                       o.created_by, o.created_at
                FROM learning_character_occurrences o
                LEFT JOIN media_assets ma ON ma.id = o.stroke_asset_id
                LEFT JOIN media_objects mo ON mo.id = ma.object_id
                WHERE o.word_id = ? AND o.word_revision_no = ?
                ORDER BY o.codepoint_position
                """,
                (rs, i) -> {
                    Integer declared = (Integer) rs.getObject("declared_stroke_count");
                    Long liveSize = (Long) rs.getObject("live_size_bytes");
                    return new StoredOccurrenceRow(
                            rs.getObject("word_id", UUID.class),
                            rs.getInt("word_revision_no"),
                            rs.getInt("codepoint_position"),
                            rs.getObject("character_id", UUID.class),
                            rs.getInt("character_revision_no"),
                            rs.getObject("stroke_asset_id", UUID.class),
                            declared,
                            StrokeEligibilityStatus.valueOf(rs.getString("eligibility_status")),
                            rs.getString("blocking_reason"),
                            rs.getString("verification_evidence_ref"),
                            rs.getString("live_status"),
                            rs.getString("live_review_status"),
                            rs.getString("live_rights_status"),
                            rs.getString("live_sha256"),
                            liveSize,
                            rs.getString("live_storage_key"),
                            rs.getObject("created_by", UUID.class),
                            rs.getTimestamp("created_at").toInstant());
                },
                wordId,
                wordRevisionNo);
    }
}
