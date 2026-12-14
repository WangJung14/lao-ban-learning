package com.laoban.learning.infrastructure.persistence;

import com.laoban.learning.application.port.out.D1CandidateValidationRepository;
import com.laoban.learning.domain.D1CandidateValidation.Decision;
import com.laoban.learning.domain.D1CandidateValidation.Payload;
import com.laoban.learning.domain.D1CandidateValidation.Report;
import com.laoban.learning.domain.D1CandidateValidation.Result;
import com.laoban.learning.infrastructure.json.D1CanonicalJson;
import com.laoban.learning.infrastructure.json.D1PublicationDigests;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcD1CandidateValidationRepository implements D1CandidateValidationRepository {
    private final JdbcTemplate jdbc;

    public JdbcD1CandidateValidationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static void tx() {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Candidate validation requires transaction");
    }

    @Override
    public void insert(Report r) {
        tx();
        var payload =
                D1CanonicalJson.parseStored(
                        r.payload().canonicalJson().getBytes(StandardCharsets.UTF_8));
        if (!D1CanonicalJson.digest(payload).equals(r.payload().digest()))
            throw new IllegalArgumentException("Candidate report digest mismatch");
        jdbc.update(
                """
INSERT INTO learning_d1_candidate_validation_reports
(id,draft_id,draft_version,materialization_id,rights_id,actor_id,report_digest,payload)
VALUES (?,?,?,?,?,?,?,?::jsonb)
""",
                r.id(),
                r.draftId(),
                r.version(),
                r.materializationId(),
                r.rightsId(),
                r.actorId(),
                r.payload().digest(),
                r.payload().canonicalJson());
    }

    private Report mapReport(ResultSet r, int i) throws SQLException {
        var payload =
                D1CanonicalJson.parseStored(
                        r.getString("payload").getBytes(StandardCharsets.UTF_8));
        String digest = D1CanonicalJson.digest(payload);
        if (!digest.equals(r.getString("report_digest")))
            throw new IllegalStateException("Candidate report digest mismatch");
        return new Report(
                r.getObject("id", UUID.class),
                r.getObject("draft_id", UUID.class),
                r.getLong("draft_version"),
                r.getObject("materialization_id", UUID.class),
                r.getObject("rights_id", UUID.class),
                r.getObject("actor_id", UUID.class),
                new Payload(D1CanonicalJson.canonical(payload), digest));
    }

    @Override
    public Optional<Report> report(UUID draftId, UUID id) {
        tx();
        return jdbc
                .query(
                        """
SELECT * FROM learning_d1_candidate_validation_reports WHERE draft_id=? AND id=?
""",
                        this::mapReport,
                        draftId,
                        id)
                .stream()
                .findFirst();
    }

    @Override
    public Optional<Report> latest(UUID draftId) {
        tx();
        return jdbc
                .query(
                        """
SELECT * FROM learning_d1_candidate_validation_reports WHERE draft_id=?
ORDER BY sequence DESC LIMIT 1
""",
                        this::mapReport,
                        draftId)
                .stream()
                .findFirst();
    }

    private Decision mapDecision(ResultSet r, int i) throws SQLException {
        return new Decision(
                r.getObject("id", UUID.class),
                r.getObject("draft_id", UUID.class),
                r.getObject("report_id", UUID.class),
                r.getObject("reviewer_id", UUID.class),
                Result.valueOf(r.getString("result")),
                r.getString("approval_digest"),
                r.getObject("previous_id", UUID.class));
    }

    @Override
    public Optional<Decision> decision(UUID draftId, UUID id) {
        tx();
        return jdbc
                .query(
                        """
SELECT * FROM learning_d1_candidate_validation_decisions WHERE draft_id=? AND id=?
""",
                        this::mapDecision,
                        draftId,
                        id)
                .stream()
                .findFirst();
    }

    @Override
    public Optional<Decision> latestDecision(UUID reportId) {
        tx();
        return jdbc
                .query(
                        """
SELECT * FROM learning_d1_candidate_validation_decisions WHERE report_id=?
ORDER BY sequence DESC LIMIT 1
""",
                        this::mapDecision,
                        reportId)
                .stream()
                .findFirst();
    }

    @Override
    public void insertDecision(Decision d, String evidenceRef) {
        tx();
        var report = report(d.draftId(), d.reportId()).orElseThrow();
        String expected =
                d.result() == Result.APPROVED
                        ? D1CanonicalJson.digest(
                                D1PublicationDigests.approvalPayload(
                                        report.payload().digest(),
                                        new D1PublicationDigests.Approval(
                                                d.id(),
                                                d.reviewerId(),
                                                "APPROVED",
                                                true,
                                                report.payload().digest()),
                                        report.actorId()))
                        : null;
        if (!java.util.Objects.equals(expected, d.approvalDigest()))
            throw new IllegalArgumentException("Candidate approval digest mismatch");
        jdbc.update(
                """
INSERT INTO learning_d1_candidate_validation_decisions
(id,draft_id,report_id,reviewer_id,result,approval_digest,previous_id,evidence_ref)
VALUES (?,?,?,?,?,?,?,?)
""",
                d.id(),
                d.draftId(),
                d.reportId(),
                d.reviewerId(),
                d.result().name(),
                d.approvalDigest(),
                d.previousId(),
                evidenceRef);
    }
}
