package com.laoban.learning.infrastructure.persistence;

import com.laoban.learning.application.port.out.D1AudioAttestationRepository;
import com.laoban.learning.domain.AuthoringDraft.Snapshot;
import com.laoban.learning.domain.D1AudioAttestation.Candidate;
import com.laoban.learning.domain.D1AudioAttestation.Command;
import com.laoban.learning.domain.D1AudioAttestation.Decision;
import com.laoban.learning.domain.D1AudioAttestation.Receipt;
import com.laoban.learning.domain.D1Authoring.Ref;
import com.laoban.learning.infrastructure.json.D1AudioAttestationJson;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcD1AudioAttestationRepository implements D1AudioAttestationRepository {
    private final JdbcTemplate jdbc;

    public JdbcD1AudioAttestationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static void tx() {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("D1 audio evidence requires transaction");
    }

    @Override
    public Optional<Candidate> capture(Snapshot draft, Command command) {
        tx();
        jdbc.query(
                """
SELECT a.id FROM media_assets a WHERE a.id IN
 (SELECT m.asset_id FROM offline_release_media m WHERE m.release_id=? AND m.association_id=?
    AND m.entity_type='WORD' AND m.media_type='AUDIO') ORDER BY a.id FOR UPDATE
""",
                (r, i) -> r.getObject(1, UUID.class),
                draft.dependency().releaseId(),
                command.associationId());
        return jdbc
                .query(
                        """
SELECT * FROM learning_d1_audio_candidates
WHERE draft_id=? AND reading_id=? AND reading_revision=? AND association_id=?
""",
                        (r, i) ->
                                new Candidate(
                                        r.getObject("draft_id", UUID.class),
                                        r.getLong("draft_version"),
                                        new Ref(
                                                r.getObject("reading_id", UUID.class),
                                                r.getLong("reading_revision")),
                                        r.getString("reading_digest"),
                                        r.getString("reading_body"),
                                        r.getObject("association_id", UUID.class),
                                        r.getObject("asset_id", UUID.class),
                                        r.getLong("asset_row_version"),
                                        r.getString("hanzi"),
                                        r.getString("format"),
                                        r.getString("sha256"),
                                        r.getLong("size_bytes"),
                                        r.getString("catalog")),
                        draft.id(),
                        command.reading().id(),
                        command.reading().revision(),
                        command.associationId())
                .stream()
                .findFirst();
    }

    @Override
    public Optional<Receipt> receipt(UUID draft, UUID reviewer, UUID request) {
        tx();
        return jdbc
                .query(
                        """
SELECT id,decision,request_pin,asset_ref::text FROM learning_d1_audio_attestations
WHERE draft_id=? AND reviewer_id=? AND request_id=?
""",
                        (r, i) ->
                                new Receipt(
                                        r.getObject(1, UUID.class),
                                        Decision.valueOf(r.getString(2)),
                                        r.getString(3),
                                        r.getString(4)),
                        draft,
                        reviewer,
                        request)
                .stream()
                .findFirst();
    }

    @Override
    public Optional<UUID> latest(UUID draft, UUID reading, UUID association) {
        tx();
        return jdbc
                .query(
                        """
SELECT id FROM learning_d1_audio_attestations WHERE draft_id=? AND reading_id=?
 AND association_id=? ORDER BY sequence DESC LIMIT 1
""",
                        (r, i) -> r.getObject(1, UUID.class),
                        draft,
                        reading,
                        association)
                .stream()
                .findFirst();
    }

    @Override
    public Receipt insert(UUID id, UUID reviewer, Candidate candidate, Command command) {
        tx();
        String assetRef = D1AudioAttestationJson.assetRef(id, reviewer, candidate, command);
        jdbc.update(
                """
INSERT INTO learning_d1_audio_attestations(id,draft_id,draft_version,reading_id,reading_revision,
 reading_digest,association_id,asset_id,asset_row_version,reviewer_id,decision,evidence_ref,
 request_id,request_pin,asset_ref,previous_id) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?::jsonb,?)
""",
                id,
                candidate.draftId(),
                candidate.draftVersion(),
                candidate.reading().id(),
                candidate.reading().revision(),
                candidate.readingDigest(),
                candidate.associationId(),
                candidate.assetId(),
                candidate.assetRowVersion(),
                reviewer,
                command.decision().name(),
                command.evidenceRef(),
                command.requestId(),
                command.requestPin(),
                assetRef,
                command.expectedPrevious());
        return receipt(candidate.draftId(), reviewer, command.requestId()).orElseThrow();
    }
}
