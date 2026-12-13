package com.laoban.learning.infrastructure.persistence;

import com.laoban.learning.application.port.out.D1MediaEvidenceRepository;
import com.laoban.learning.domain.AuthoringDraft;
import com.laoban.learning.domain.D1MediaEvidence;
import com.laoban.offline.application.port.in.OfflineCatalogRightsReader;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.UUID;

@Repository
public class JdbcD1MediaEvidenceRepository implements D1MediaEvidenceRepository {
    private final JdbcTemplate jdbc;
    private final OfflineCatalogRightsReader rights;

    public JdbcD1MediaEvidenceRepository(JdbcTemplate jdbc, OfflineCatalogRightsReader rights) {
        this.jdbc = jdbc;
        this.rights = rights;
    }

    @Override
    public D1MediaEvidence.Snapshot capture(AuthoringDraft.Snapshot draft) {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Media snapshot needs transaction");
        UUID release = draft.dependency().releaseId();
        var locked =
                jdbc.query(
                        """
SELECT id FROM media_assets WHERE id IN(SELECT asset_id FROM offline_release_media
    WHERE release_id=?)
ORDER BY id LIMIT 8193 FOR UPDATE
""",
                        (r, i) -> r.getObject("id", UUID.class),
                        release);
        AuthoringDraft.require(
                locked.size() <= 8192,
                "PAYLOAD_TOO_LARGE",
                "Media snapshot exceeds candidate asset bound");
        var assets =
                jdbc.query(
                        """
SELECT p.asset_id,p.row_version,p.format,p.sha256,p.size_bytes,p.decision_id,p.allowed
FROM offline_release_asset_policy p
WHERE p.release_id=?
ORDER BY p.asset_id LIMIT 8193
""",
                        (r, i) ->
                                new D1MediaEvidence.Asset(
                                        r.getObject("asset_id", UUID.class),
                                        r.getLong("row_version"),
                                        r.getString("format"),
                                        r.getString("sha256"),
                                        r.getLong("size_bytes"),
                                        r.getObject("decision_id", UUID.class),
                                        r.getBoolean("allowed")),
                        release);
        AuthoringDraft.require(
                locked.equals(assets.stream().map(D1MediaEvidence.Asset::id).toList()),
                "STALE_EVIDENCE",
                "Catalog asset set changed while acquiring locks");
        UUID text =
                jdbc
                        .query(
                                """
SELECT text_decision_id FROM offline_release_eligible WHERE release_id=? AND content_digest=?
""",
                                (r, i) -> r.getObject("text_decision_id", UUID.class),
                                release,
                                draft.dependency().contentDigest())
                        .stream()
                        .findFirst()
                        .orElse(null);
        long missingAudio =
                jdbc.queryForObject(
                        """
SELECT count(*) FROM release_words w WHERE w.release_id=? AND NOT EXISTS(
    SELECT 1 FROM word_revision_media m WHERE m.word_id=w.word_id
        AND m.revision_no=w.revision_no AND m.media_type='AUDIO' AND m.is_default)
""",
                        Long.class,
                        release);
        long missingStroke =
                jdbc.queryForObject(
                        """
SELECT count(*) FROM release_character_revisions c WHERE c.release_id=? AND NOT EXISTS(
    SELECT 1 FROM character_revision_media m WHERE m.character_id=c.character_id
        AND m.revision_no=c.character_revision_no AND m.media_type='STROKE_DATA')
""",
                        Long.class,
                        release);
        // Reuse the exact V1 rights computation, including every pinned optional asset.
        // The caller holds the catalog fence and all asset row locks during this read.
        String catalogRightsDigest =
                rights.currentDigest(
                                release,
                                draft.dependency().levelId(),
                                draft.dependency().contentDigest(),
                                text,
                                assets.stream()
                                        .map(
                                                a ->
                                                        new OfflineCatalogRightsReader.AssetPin(
                                                                a.id(),
                                                                a.rowVersion(),
                                                                a.format(),
                                                                a.sha256(),
                                                                a.sizeBytes(),
                                                                a.offlineDecisionId(),
                                                                a.allowed()))
                                        .toList())
                        .orElse(null);
        return new D1MediaEvidence.Snapshot(
                draft.id(),
                draft.version(),
                draft.dependency(),
                text,
                catalogRightsDigest,
                missingAudio,
                missingStroke,
                assets);
    }
}
