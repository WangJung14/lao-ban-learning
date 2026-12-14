package com.laoban.learning.infrastructure.persistence;

import com.laoban.learning.application.port.out.LearningCandidateEvidenceRepository;
import com.laoban.learning.domain.AuthoringDraft;
import com.laoban.learning.domain.CandidateEvidence;
import com.laoban.learning.domain.CandidateEvidence.Activation;
import com.laoban.learning.domain.CandidateEvidence.Active;
import com.laoban.learning.domain.CandidateEvidence.Counts;
import com.laoban.learning.domain.CandidateEvidence.Decision;
import com.laoban.learning.domain.CandidateEvidence.Duty;
import com.laoban.learning.domain.CandidateEvidence.Pin;
import com.laoban.learning.domain.CandidateEvidence.Receipt;
import com.laoban.learning.domain.CandidateEvidence.Rehearse;
import com.laoban.learning.domain.CandidateEvidence.Report;
import com.laoban.learning.domain.CandidateEvidence.Review;
import com.laoban.learning.domain.CandidateEvidence.Seal;
import com.laoban.learning.domain.CandidateEvidence.Snapshot;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcLearningCandidateEvidenceRepository
        implements LearningCandidateEvidenceRepository {
    private final JdbcTemplate jdbc;

    public JdbcLearningCandidateEvidenceRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static void tx() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Candidate evidence requires a transaction");
        }
    }

    private static UUID id(ResultSet row, String name) throws SQLException {
        return row.getObject(name, UUID.class);
    }

    @Override
    public boolean lockAdmins(UUID actor, UUID reviewer, UUID rightsActor) {
        tx();
        var expected = new HashSet<>(List.of(actor, reviewer, rightsActor));
        var actual =
                jdbc.query(
                        """
                        SELECT id FROM identity_users
                        WHERE id IN (?,?,?) AND role='ADMIN' AND status='ACTIVE'
                        ORDER BY id FOR SHARE
                        """,
                        (r, i) -> id(r, "id"),
                        actor,
                        reviewer,
                        rightsActor);
        return expected.equals(new HashSet<>(actual));
    }

    @Override
    public boolean lockDuty(UUID actor, Duty duty) {
        tx();
        return !jdbc.query(
                        """
                        SELECT actor_id FROM learning_candidate_duties
                        WHERE actor_id=? AND duty=? FOR SHARE
                        """,
                        (r, i) -> id(r, "actor_id"),
                        actor,
                        duty.name())
                .isEmpty();
    }

    @Override
    public boolean hasEdited(UUID actor, UUID draftId) {
        tx();
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        """
SELECT EXISTS(SELECT 1 FROM learning_authoring_drafts WHERE id=? AND created_by=?)
    OR EXISTS(SELECT 1 FROM learning_authoring_receipts WHERE draft_id=? AND actor_id=?)
    OR EXISTS(SELECT 1 FROM learning_authoring_words w
        JOIN learning_target_revisions t ON t.target_id=w.target_id AND t.revision_no=w.target_revision_no
        JOIN learning_card_versions c ON c.card_id=w.card_id AND c.semantic_version=w.card_semantic_version
        JOIN learning_review_policies p ON p.policy_id=c.review_policy_id AND p.revision_no=c.review_policy_revision_no
        JOIN learning_rubric_revisions r ON r.rubric_id=c.rubric_id AND r.revision_no=c.rubric_revision_no
        WHERE w.draft_id=? AND ? IN (t.created_by,c.created_by,p.created_by,r.created_by))
    OR EXISTS(SELECT 1 FROM learning_authoring_quizzes q
        JOIN learning_quiz_templates t ON t.template_id=q.template_id AND t.revision_no=q.template_revision_no
        JOIN learning_rubric_revisions r ON r.rubric_id=q.rubric_id AND r.revision_no=q.rubric_revision_no
        WHERE q.draft_id=? AND ? IN (t.created_by,r.created_by))
    OR EXISTS(SELECT 1 FROM learning_authoring_words w
        JOIN learning_character_occurrences c ON c.word_id=w.word_id AND c.word_revision_no=w.word_revision_no
        WHERE w.draft_id=? AND c.created_by=?)
    OR EXISTS(SELECT 1 FROM learning_authoring_words w
        JOIN learning_audio_links a ON a.target_id=w.target_id AND a.target_revision_no=w.target_revision_no
        WHERE w.draft_id=? AND a.created_by=?)
""",
                        Boolean.class,
                        draftId,
                        actor,
                        draftId,
                        actor,
                        draftId,
                        actor,
                        draftId,
                        actor,
                        draftId,
                        actor,
                        draftId,
                        actor));
    }

    @Override
    public Snapshot capture(AuthoringDraft.Snapshot draft, AuthoringDraft.Coverage coverage) {
        tx();
        UUID draftId = draft.id();
        // Lock current selected assets in database UUID order. No file I/O in this transaction.
        var locked =
                jdbc.query(
                        """
SELECT a.id FROM media_assets a WHERE a.id IN
    (SELECT asset_id FROM learning_candidate_selected_assets WHERE draft_id=?)
ORDER BY a.id FOR UPDATE
""",
                        (r, i) -> id(r, "id"),
                        draftId);
        var current =
                jdbc.query(
                        """
SELECT asset_id FROM learning_candidate_selected_assets WHERE draft_id=? ORDER BY asset_id
""",
                        (r, i) -> id(r, "asset_id"),
                        draftId);
        AuthoringDraft.require(
                locked.equals(current),
                "ASSET_SET_CHANGED",
                "Selected assets changed during capture");
        var content =
                jdbc.query(
                        """
SELECT kind,pin_key,pin_value FROM learning_candidate_content_pins WHERE draft_id=?
""",
                        (r, i) ->
                                new Pin(
                                        r.getString("kind"),
                                        r.getString("pin_key"),
                                        r.getString("pin_value")),
                        draftId);
        var rights =
                new ArrayList<>(
                        jdbc.query(
                                """
SELECT s.asset_id::text AS key, concat_ws(':',a.row_version,a.status,a.review_status,
    a.rights_status,o.sha256,o.size_bytes,coalesce(d.id::text,'ABSENT'),
    coalesce(d.allowed::text,'ABSENT'),coalesce(d.asset_row_version::text,'ABSENT')) AS val
FROM learning_candidate_selected_assets s
JOIN media_assets a ON a.id=s.asset_id JOIN media_objects o ON o.id=a.object_id
LEFT JOIN LATERAL (SELECT id,allowed,asset_row_version FROM offline_media_decisions
    WHERE asset_id=a.id ORDER BY decision_sequence DESC LIMIT 1) d ON true
WHERE s.draft_id=?
""",
                                (r, i) -> new Pin("ASSET", r.getString("key"), r.getString("val")),
                                draftId));
        var text =
                jdbc.query(
                        """
                        SELECT id::text AS key,concat_ws(':',status,offline_allowed) AS val
                        FROM release_distribution_decisions WHERE release_id=? AND content_digest=?
                        ORDER BY decision_sequence DESC LIMIT 1
                        """,
                        (r, i) -> new Pin("CATALOG_RIGHTS", r.getString("key"), r.getString("val")),
                        draft.dependency().releaseId(),
                        draft.dependency().contentDigest());
        rights.addAll(text);
        boolean textAllowed =
                Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                """
SELECT EXISTS(SELECT 1 FROM offline_release_eligible WHERE release_id=? AND content_digest=?)
""",
                                Boolean.class,
                                draft.dependency().releaseId(),
                                draft.dependency().contentDigest()));
        long missingAudio =
                number(
                        """
SELECT count(*) FROM learning_authoring_words w
JOIN learning_target_revisions t ON t.target_id=w.target_id AND t.revision_no=w.target_revision_no
WHERE w.draft_id=? AND NOT EXISTS (
    SELECT 1 FROM learning_audio_links a
    JOIN learning_authoring_quizzes q ON q.draft_id=w.draft_id AND q.word_id=w.word_id
        AND q.question_kind='AUDIO_TO_HANZI'
    JOIN learning_rubric_revisions r ON r.rubric_id=q.rubric_id AND r.revision_no=q.rubric_revision_no
    WHERE a.target_id=w.target_id AND a.target_revision_no=w.target_revision_no
        AND a.reading_role='LEXICAL' AND a.canonical_reading_key=t.canonical_reading
        AND a.eligibility_status='ELIGIBLE' AND a.audio_asset_id=r.audio_asset_id
)
""",
                        draftId);
        long missingStroke =
                number(
                        """
SELECT count(*) FROM learning_authoring_words w
WHERE w.draft_id=? AND (
    NOT EXISTS (SELECT 1 FROM word_character_links l
        WHERE l.word_id=w.word_id AND l.revision_no=w.word_revision_no)
    OR EXISTS (SELECT 1 FROM word_character_links l
        WHERE l.word_id=w.word_id AND l.revision_no=w.word_revision_no
        AND NOT EXISTS (SELECT 1 FROM learning_character_occurrences c
            WHERE c.word_id=w.word_id AND c.word_revision_no=w.word_revision_no
                AND c.codepoint_position=l.position AND c.character_id=l.character_id
                AND c.character_revision_no=l.character_revision_no
                AND c.eligibility_status='ELIGIBLE' AND c.stroke_asset_id IS NOT NULL))
)
""",
                        draftId);
        long ineligible =
                number(
                        """
                        SELECT count(*) FROM learning_candidate_selected_assets s WHERE s.draft_id=?
                        AND NOT EXISTS (SELECT 1 FROM offline_release_asset_policy p
                            WHERE p.release_id=? AND p.asset_id=s.asset_id AND p.allowed)
                        """,
                        draftId,
                        draft.dependency().releaseId());
        // A final reread detects changed selected pins from append-only upstream writers.
        // This does not establish a globally reviewed writer fence; only a rehearsal.
        var end =
                jdbc.query(
                        """
SELECT kind,pin_key,pin_value FROM learning_candidate_content_pins WHERE draft_id=?
""",
                        (r, i) ->
                                new Pin(
                                        r.getString("kind"),
                                        r.getString("pin_key"),
                                        r.getString("pin_value")),
                        draftId);
        String contentPin = CandidateEvidence.pins("content", draft, content);
        AuthoringDraft.require(
                contentPin.equals(CandidateEvidence.pins("content", draft, end)),
                "CONTENT_SET_CHANGED",
                "Definition pins changed during capture");
        return new Snapshot(
                draftId,
                draft.version(),
                contentPin,
                CandidateEvidence.pins("rights", draft, rights),
                new Counts(
                        coverage.catalogWords(),
                        coverage.boundWords(),
                        coverage.wordsWithFourQuizzes(),
                        missingAudio,
                        missingStroke,
                        ineligible,
                        textAllowed));
    }

    private long number(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    @Override
    public void insertReport(Report report) {
        tx();
        var s = report.snapshot();
        var c = s.counts();
        jdbc.update(
                """
INSERT INTO learning_candidate_reports(id,draft_id,draft_version,content_pin,rights_pin,
    catalog_words,bound_words,complete_quizzes,missing_audio,missing_stroke,ineligible_assets,
    catalog_rights_current,actor_id)
VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)
""",
                report.id(),
                s.draftId(),
                s.version(),
                s.contentPin(),
                s.rightsPin(),
                c.catalogWords(),
                c.boundWords(),
                c.completeQuizzes(),
                c.missingAudio(),
                c.missingStroke(),
                c.ineligibleAssets(),
                c.catalogRightsCurrent(),
                report.actorId());
    }

    @Override
    public Optional<Report> report(UUID draftId, UUID reportId) {
        tx();
        return jdbc
                .query(
                        """
                        SELECT * FROM learning_candidate_reports WHERE id=? AND draft_id=?
                        """,
                        (r, i) ->
                                new Report(
                                        id(r, "id"),
                                        new Snapshot(
                                                id(r, "draft_id"),
                                                r.getLong("draft_version"),
                                                r.getString("content_pin"),
                                                r.getString("rights_pin"),
                                                new Counts(
                                                        r.getLong("catalog_words"),
                                                        r.getLong("bound_words"),
                                                        r.getLong("complete_quizzes"),
                                                        r.getLong("missing_audio"),
                                                        r.getLong("missing_stroke"),
                                                        r.getLong("ineligible_assets"),
                                                        r.getBoolean("catalog_rights_current"))),
                                        id(r, "actor_id")),
                        reportId,
                        draftId)
                .stream()
                .findFirst();
    }

    @Override
    public Optional<UUID> latestReportId(UUID draftId) {
        tx();
        return jdbc
                .query(
                        """
SELECT id FROM learning_candidate_reports WHERE draft_id=? ORDER BY sequence DESC LIMIT 1
""",
                        (r, i) -> id(r, "id"),
                        draftId)
                .stream()
                .findFirst();
    }

    private Decision mapDecision(ResultSet r, int i) throws SQLException {
        return new Decision(
                id(r, "id"),
                id(r, "report_id"),
                Duty.valueOf(r.getString("duty")),
                id(r, "actor_id"),
                r.getBoolean("approved"),
                id(r, "previous_id"));
    }

    @Override
    public Optional<Decision> decision(UUID id) {
        tx();
        return jdbc
                .query(
                        "SELECT * FROM learning_candidate_decisions WHERE id=?",
                        this::mapDecision,
                        id)
                .stream()
                .findFirst();
    }

    @Override
    public Optional<Decision> latestDecision(UUID reportId, Duty duty) {
        tx();
        return jdbc
                .query(
                        """
                        SELECT * FROM learning_candidate_decisions WHERE report_id=? AND duty=?
                        ORDER BY sequence DESC LIMIT 1
                        """,
                        this::mapDecision,
                        reportId,
                        duty.name())
                .stream()
                .findFirst();
    }

    @Override
    public void insertDecision(UUID id, UUID actor, Review review) {
        tx();
        jdbc.update(
                """
INSERT INTO learning_candidate_decisions(id,draft_id,report_id,duty,actor_id,approved,evidence_ref,previous_id)
VALUES (?,?,?,?,?,?,?,?)
""",
                id,
                review.draftId(),
                review.reportId(),
                review.duty().name(),
                actor,
                review.approved(),
                review.evidenceRef(),
                review.expectedPreviousId());
    }

    @Override
    public void insertRehearsal(UUID id, UUID actor, Rehearse command) {
        tx();
        jdbc.update(
                """
INSERT INTO learning_candidate_rehearsals(id,draft_id,report_id,editorial_id,rights_id,action,actor_id)
VALUES (?,?,?,?,?,?,?)
""",
                id,
                command.draftId(),
                command.reportId(),
                command.editorialId(),
                command.rightsId(),
                command.action().name(),
                actor);
    }

    @Override
    public Active active(UUID levelId) {
        tx();
        return jdbc
                .query(
                        """
SELECT draft_id,activation_sequence FROM learning_candidate_activation_events
WHERE level_id=? ORDER BY activation_sequence DESC LIMIT 1
""",
                        (r, i) -> new Active(id(r, "draft_id"), r.getLong("activation_sequence")),
                        levelId)
                .stream()
                .findFirst()
                .orElseGet(Active::empty);
    }

    @Override
    public Optional<Seal> seal(UUID draftId) {
        tx();
        return jdbc
                .query(
                        """
SELECT draft_id,report_id,editorial_id,rights_id FROM learning_candidate_seals WHERE draft_id=?
""",
                        (r, i) ->
                                new Seal(
                                        id(r, "draft_id"),
                                        id(r, "report_id"),
                                        id(r, "editorial_id"),
                                        id(r, "rights_id")),
                        draftId)
                .stream()
                .findFirst();
    }

    @Override
    public void insertSeal(UUID actor, Seal seal) {
        tx();
        jdbc.update(
                """
INSERT INTO learning_candidate_seals(draft_id,report_id,editorial_id,rights_id,actor_id)
VALUES (?,?,?,?,?)
""",
                seal.draftId(),
                seal.reportId(),
                seal.editorialId(),
                seal.rightsId(),
                actor);
    }

    @Override
    public boolean closeDraft(UUID draftId, long version) {
        tx();
        return jdbc.update(
                        """
                        UPDATE learning_authoring_drafts SET closed_at=clock_timestamp()
                        WHERE id=? AND row_version=? AND closed_at IS NULL
                        """,
                        draftId,
                        version)
                == 1;
    }

    @Override
    public void insertActivation(
            UUID id, UUID actor, UUID levelId, Activation command, long sequence) {
        tx();
        jdbc.update(
                """
INSERT INTO learning_candidate_activation_events(id,level_id,draft_id,previous_draft_id,
    activation_sequence,action,actor_id)
VALUES (?,?,?,?,?,?,?)
""",
                id,
                levelId,
                command.draftId(),
                command.expectedActiveDraftId(),
                sequence,
                command.action().name(),
                actor);
    }

    @Override
    public Optional<Receipt> receipt(UUID actor, UUID draftId, UUID requestId) {
        tx();
        return jdbc
                .query(
                        """
SELECT operation,payload_pin,result_id FROM learning_candidate_command_receipts
WHERE actor_id=? AND draft_id=? AND request_id=?
""",
                        (r, i) ->
                                new Receipt(
                                        r.getString("operation"),
                                        r.getString("payload_pin"),
                                        id(r, "result_id")),
                        actor,
                        draftId,
                        requestId)
                .stream()
                .findFirst();
    }

    @Override
    public void record(UUID actor, UUID draftId, UUID requestId, Receipt receipt) {
        tx();
        jdbc.update(
                """
INSERT INTO learning_candidate_command_receipts(actor_id,draft_id,request_id,operation,payload_pin,result_id)
VALUES (?,?,?,?,?,?)
""",
                actor,
                draftId,
                requestId,
                receipt.operation(),
                receipt.payloadPin(),
                receipt.resultId());
    }
}
