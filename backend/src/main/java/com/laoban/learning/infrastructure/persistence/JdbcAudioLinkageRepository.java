package com.laoban.learning.infrastructure.persistence;

import com.laoban.learning.application.model.AudioLinkageDtos.AssociatedAudioAssetSnapshot;
import com.laoban.learning.application.model.AudioLinkageDtos.StoredAudioLinkRow;
import com.laoban.learning.application.model.AudioLinkageDtos.TargetWordBinding;
import com.laoban.learning.application.port.out.AudioLinkageRepository;
import com.laoban.learning.domain.AudioLinkageDomainRules.AudioEligibilityStatus;
import com.laoban.learning.domain.AudioLinkageDomainRules.ReadingRole;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcAudioLinkageRepository implements AudioLinkageRepository {
    private static final String SELECT_LINK_WITH_LIVE_MEDIA =
            """
            SELECT l.id, l.target_id, l.target_revision_no,
                   l.word_id, l.word_revision_no, l.character_id, l.character_revision_no,
                   l.reading_role, l.reading_display, l.canonical_reading_key,
                   l.audio_asset_id, l.asset_object_sha256,
                   l.eligibility_status, l.unavailable_reason, l.verification_evidence_ref,
                   ma.status AS live_status, ma.review_status AS live_review_status,
                   ma.rights_status AS live_rights_status,
                   mo.size_bytes AS live_size_bytes, mo.storage_key AS live_storage_key,
                   l.created_by, l.created_at
            FROM learning_audio_links l
            LEFT JOIN media_assets ma ON ma.id = l.audio_asset_id
            LEFT JOIN media_objects mo ON mo.id = ma.object_id
            """;

    private final JdbcTemplate jdbc;

    public JdbcAudioLinkageRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<TargetWordBinding> findTargetWordBinding(UUID targetId, int targetRevisionNo) {
        List<TargetWordBinding> rows =
                jdbc.query(
                        """
                        SELECT target_id, revision_no, word_id, word_revision_no, canonical_reading
                        FROM learning_target_revisions
                        WHERE target_id = ? AND revision_no = ?
                        """,
                        (rs, i) ->
                                new TargetWordBinding(
                                        rs.getObject("target_id", UUID.class),
                                        rs.getInt("revision_no"),
                                        rs.getObject("word_id", UUID.class),
                                        rs.getInt("word_revision_no"),
                                        rs.getString("canonical_reading")),
                        targetId,
                        targetRevisionNo);
        return rows.stream().findFirst();
    }

    @Override
    public boolean existsWordCharacterLink(
            UUID wordId, int wordRevisionNo, UUID characterId, int characterRevisionNo) {
        Integer count =
                jdbc.queryForObject(
                        """
                        SELECT count(*)
                        FROM word_character_links
                        WHERE word_id = ? AND revision_no = ?
                          AND character_id = ? AND character_revision_no = ?
                        """,
                        Integer.class,
                        wordId,
                        wordRevisionNo,
                        characterId,
                        characterRevisionNo);
        return count != null && count > 0;
    }

    @Override
    public Optional<AssociatedAudioAssetSnapshot> findWordRevisionAudioAsset(
            UUID wordId, int wordRevisionNo, UUID audioAssetId) {
        List<AssociatedAudioAssetSnapshot> rows =
                jdbc.query(
                        """
                        SELECT ma.id, ma.media_type, wrm.reading, ma.status, ma.review_status,
                               ma.rights_status, mo.sha256, mo.size_bytes, mo.storage_key
                        FROM word_revision_media wrm
                        JOIN media_assets ma ON ma.id = wrm.asset_id AND ma.media_type = wrm.media_type
                        JOIN media_objects mo ON mo.id = ma.object_id
                        WHERE wrm.word_id = ? AND wrm.revision_no = ?
                          AND wrm.asset_id = ? AND wrm.media_type = 'AUDIO'
                        """,
                        this::mapAssetSnapshot,
                        wordId,
                        wordRevisionNo,
                        audioAssetId);
        return rows.stream().findFirst();
    }

    @Override
    public Optional<AssociatedAudioAssetSnapshot> findCharacterRevisionAudioAsset(
            UUID characterId, int characterRevisionNo, UUID audioAssetId) {
        List<AssociatedAudioAssetSnapshot> rows =
                jdbc.query(
                        """
                        SELECT ma.id, ma.media_type, crm.reading, ma.status, ma.review_status,
                               ma.rights_status, mo.sha256, mo.size_bytes, mo.storage_key
                        FROM character_revision_media crm
                        JOIN media_assets ma ON ma.id = crm.asset_id AND ma.media_type = crm.media_type
                        JOIN media_objects mo ON mo.id = ma.object_id
                        WHERE crm.character_id = ? AND crm.revision_no = ?
                          AND crm.asset_id = ? AND crm.media_type = 'AUDIO'
                        """,
                        this::mapAssetSnapshot,
                        characterId,
                        characterRevisionNo,
                        audioAssetId);
        return rows.stream().findFirst();
    }

    @Override
    public void insertAudioLink(
            UUID id,
            UUID targetId,
            int targetRevisionNo,
            UUID wordId,
            Integer wordRevisionNo,
            UUID characterId,
            Integer characterRevisionNo,
            ReadingRole readingRole,
            String readingDisplay,
            String canonicalReadingKey,
            UUID audioAssetId,
            String assetObjectSha256,
            AudioEligibilityStatus snapshotStatus,
            String unavailableReason,
            String snapshotAssetStatus,
            String snapshotReviewStatus,
            String snapshotRightsStatus,
            String verificationEvidenceRef,
            UUID actorId) {
        String mediaType = audioAssetId == null ? null : "AUDIO";
        jdbc.update(
                """
                INSERT INTO learning_audio_links(
                    id, target_id, target_revision_no,
                    word_id, word_revision_no, character_id, character_revision_no,
                    reading_role, reading_display, canonical_reading_key,
                    audio_asset_id, audio_media_type, asset_object_sha256,
                    eligibility_status, unavailable_reason,
                    snapshot_asset_status, snapshot_review_status, snapshot_rights_status,
                    verification_evidence_ref, created_by
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                new Object[] {
                    id,
                    targetId,
                    targetRevisionNo,
                    wordId,
                    wordRevisionNo,
                    characterId,
                    characterRevisionNo,
                    readingRole.name(),
                    readingDisplay,
                    canonicalReadingKey,
                    audioAssetId,
                    mediaType,
                    assetObjectSha256,
                    snapshotStatus.name(),
                    unavailableReason,
                    snapshotAssetStatus,
                    snapshotReviewStatus,
                    snapshotRightsStatus,
                    verificationEvidenceRef == null ? "" : verificationEvidenceRef,
                    actorId
                },
                new int[] {
                    Types.OTHER,
                    Types.OTHER,
                    Types.INTEGER,
                    Types.OTHER,
                    Types.INTEGER,
                    Types.OTHER,
                    Types.INTEGER,
                    Types.VARCHAR,
                    Types.VARCHAR,
                    Types.VARCHAR,
                    Types.OTHER,
                    Types.VARCHAR,
                    Types.VARCHAR,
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
    public Optional<StoredAudioLinkRow> findRowById(UUID id) {
        List<StoredAudioLinkRow> rows =
                jdbc.query(SELECT_LINK_WITH_LIVE_MEDIA + " WHERE l.id = ?", this::mapLinkRow, id);
        return rows.stream().findFirst();
    }

    @Override
    public List<StoredAudioLinkRow> findRows(UUID targetId, int targetRevisionNo) {
        return jdbc.query(
                SELECT_LINK_WITH_LIVE_MEDIA
                        + " WHERE l.target_id = ? AND l.target_revision_no = ?"
                        + " ORDER BY l.reading_role, l.canonical_reading_key",
                this::mapLinkRow,
                targetId,
                targetRevisionNo);
    }

    private AssociatedAudioAssetSnapshot mapAssetSnapshot(ResultSet rs, int rowNum)
            throws SQLException {
        return new AssociatedAudioAssetSnapshot(
                rs.getObject("id", UUID.class),
                rs.getString("media_type"),
                rs.getString("reading"),
                rs.getString("status"),
                rs.getString("review_status"),
                rs.getString("rights_status"),
                rs.getString("sha256"),
                rs.getLong("size_bytes"),
                rs.getString("storage_key"));
    }

    private StoredAudioLinkRow mapLinkRow(ResultSet rs, int rowNum) throws SQLException {
        Integer wordRev = (Integer) rs.getObject("word_revision_no");
        Integer charRev = (Integer) rs.getObject("character_revision_no");
        Long liveSize = (Long) rs.getObject("live_size_bytes");
        return new StoredAudioLinkRow(
                rs.getObject("id", UUID.class),
                rs.getObject("target_id", UUID.class),
                rs.getInt("target_revision_no"),
                rs.getObject("word_id", UUID.class),
                wordRev,
                rs.getObject("character_id", UUID.class),
                charRev,
                ReadingRole.valueOf(rs.getString("reading_role")),
                rs.getString("reading_display"),
                rs.getString("canonical_reading_key"),
                rs.getObject("audio_asset_id", UUID.class),
                rs.getString("asset_object_sha256"),
                AudioEligibilityStatus.valueOf(rs.getString("eligibility_status")),
                rs.getString("unavailable_reason"),
                rs.getString("verification_evidence_ref"),
                rs.getString("live_status"),
                rs.getString("live_review_status"),
                rs.getString("live_rights_status"),
                liveSize,
                rs.getString("live_storage_key"),
                rs.getObject("created_by", UUID.class),
                rs.getTimestamp("created_at").toInstant());
    }
}
