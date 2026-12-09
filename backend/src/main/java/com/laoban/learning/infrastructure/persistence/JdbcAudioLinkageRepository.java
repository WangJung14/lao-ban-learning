package com.laoban.learning.infrastructure.persistence;

import com.laoban.learning.application.model.AudioLinkageDtos.AudioAssetSnapshot;
import com.laoban.learning.application.model.AudioLinkageDtos.AudioLinkView;
import com.laoban.learning.application.port.out.AudioLinkageRepository;
import com.laoban.learning.domain.AudioLinkageDomainRules.AudioEligibilityStatus;
import com.laoban.learning.domain.AudioLinkageDomainRules.ReadingRole;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcAudioLinkageRepository implements AudioLinkageRepository {
    private final JdbcTemplate jdbc;

    public JdbcAudioLinkageRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean existsTargetRevision(UUID targetId, int targetRevisionNo) {
        Integer count =
                jdbc.queryForObject(
                        """
                        SELECT count(*) FROM learning_target_revisions
                        WHERE target_id = ? AND revision_no = ?
                        """,
                        Integer.class,
                        targetId,
                        targetRevisionNo);
        return count != null && count > 0;
    }

    @Override
    public Optional<AudioAssetSnapshot> findAudioAssetById(UUID assetId) {
        List<AudioAssetSnapshot> rows =
                jdbc.query(
                        """
                        SELECT a.id, a.media_type, o.sha256, a.status, a.review_status, a.rights_status
                        FROM media_assets a
                        JOIN media_objects o ON o.id = a.object_id
                        WHERE a.id = ?
                        """,
                        (rs, rowNum) ->
                                new AudioAssetSnapshot(
                                        rs.getObject("id", UUID.class),
                                        rs.getString("media_type"),
                                        rs.getString("sha256"),
                                        rs.getString("status"),
                                        rs.getString("review_status"),
                                        rs.getString("rights_status")),
                        assetId);
        return rows.stream().findFirst();
    }

    @Override
    public void insertAudioLink(
            UUID id,
            UUID targetId,
            int targetRevisionNo,
            ReadingRole readingRole,
            String readingDisplay,
            String canonicalReadingKey,
            UUID audioAssetId,
            String assetObjectSha256,
            AudioEligibilityStatus eligibilityStatus,
            String unavailableReason,
            UUID createdBy) {
        jdbc.update(
                """
                INSERT INTO learning_audio_links(
                    id, target_id, target_revision_no, reading_role,
                    reading_display, canonical_reading_key,
                    audio_asset_id, audio_media_type, asset_object_sha256,
                    eligibility_status, unavailable_reason, created_by
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                id,
                targetId,
                targetRevisionNo,
                readingRole.name(),
                readingDisplay,
                canonicalReadingKey,
                audioAssetId,
                audioAssetId == null ? null : "AUDIO",
                assetObjectSha256,
                eligibilityStatus.name(),
                unavailableReason,
                createdBy);
    }

    @Override
    public Optional<AudioLinkView> findById(UUID id) {
        List<AudioLinkView> rows =
                jdbc.query(
                        """
                        SELECT id, target_id, target_revision_no, reading_role,
                               reading_display, canonical_reading_key,
                               audio_asset_id, asset_object_sha256,
                               eligibility_status, unavailable_reason,
                               created_by, created_at
                        FROM learning_audio_links
                        WHERE id = ?
                        """,
                        this::mapRow,
                        id);
        return rows.stream().findFirst();
    }

    @Override
    public List<AudioLinkView> findLinks(UUID targetId, int targetRevisionNo) {
        return jdbc.query(
                """
                SELECT id, target_id, target_revision_no, reading_role,
                       reading_display, canonical_reading_key,
                       audio_asset_id, asset_object_sha256,
                       eligibility_status, unavailable_reason,
                       created_by, created_at
                FROM learning_audio_links
                WHERE target_id = ? AND target_revision_no = ?
                ORDER BY reading_role ASC, canonical_reading_key ASC
                """,
                this::mapRow,
                targetId,
                targetRevisionNo);
    }

    private AudioLinkView mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new AudioLinkView(
                rs.getObject("id", UUID.class),
                rs.getObject("target_id", UUID.class),
                rs.getInt("target_revision_no"),
                ReadingRole.valueOf(rs.getString("reading_role")),
                rs.getString("reading_display"),
                rs.getString("canonical_reading_key"),
                rs.getObject("audio_asset_id", UUID.class),
                rs.getString("asset_object_sha256"),
                AudioEligibilityStatus.valueOf(rs.getString("eligibility_status")),
                rs.getString("unavailable_reason"),
                rs.getObject("created_by", UUID.class),
                rs.getTimestamp("created_at").toInstant());
    }
}
