package com.laoban.learning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.laoban.learning.domain.AuthoringDraft.Create;
import com.laoban.learning.domain.D1CandidateValidation;
import com.laoban.learning.domain.D1Editorial;
import com.laoban.learning.domain.D1Editorial.DraftPins;
import com.laoban.learning.domain.D1Materialization.Plan;
import com.laoban.learning.domain.D1MediaEvidence;
import com.laoban.learning.domain.LearningValidationException;
import com.laoban.learning.infrastructure.json.D1CanonicalJson;
import com.laoban.learning.infrastructure.json.JacksonD1CandidateValidationCodec;
import com.laoban.learning.infrastructure.persistence.JdbcD1AuthoringRepository;
import com.laoban.learning.infrastructure.persistence.JdbcD1CandidateValidationRepository;
import com.laoban.learning.infrastructure.persistence.JdbcD1EditorialRepository;
import com.laoban.learning.infrastructure.persistence.JdbcD1MaterializationRepository;
import com.laoban.learning.infrastructure.persistence.JdbcLearningAuthoringDraftRepository;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.UUID;

/** Repository-level synthetic graph and rollback test, not full publication or corpus signoff. */
@Testcontainers
class D1MaterializationPostgresIntegrationTest {
    @Container
    static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>("postgres:17-alpine");

    private static final String CONTEXT = "c".repeat(64);
    private static final String REVIEW = "d".repeat(64);

    @Test
    void exactEdgesAndBundleRowsCommitTogetherAndInvalidReferenceRollsBack() throws Exception {
        var source =
                new DriverManagerDataSource(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword());
        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
        var jdbc = new JdbcTemplate(source);
        var tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        var fixture =
                tx.execute(
                        status ->
                                LearningAuthoringDraftPostgresIntegrationTest.seed(
                                        jdbc, null, false));
        var drafts = new JdbcLearningAuthoringDraftRepository(jdbc);
        var authoring = new JdbcD1AuthoringRepository(jdbc);
        var repository = new JdbcD1MaterializationRepository(jdbc);
        UUID actor = fixture.actor().userId(),
                draft = UUID.randomUUID(),
                reviewer = UUID.randomUUID();
        var mapper = new ObjectMapper();
        var graph = mapper.createObjectNode();
        UUID target = UUID.randomUUID(), reading = UUID.randomUUID(), rubric = UUID.randomUUID();
        UUID template = UUID.randomUUID();
        var targetRow = graph.putArray("targets").addObject();
        targetRow.set("ref", pin(mapper, target));
        targetRow.set("word", pin(mapper, fixture.wordA()));
        var readingRow = graph.putArray("readings").addObject();
        readingRow.set("ref", pin(mapper, reading));
        readingRow.set("target", pin(mapper, target));
        readingRow.put("normalizationVersion", "test-normalization");
        var rubricRow = graph.putArray("rubrics").addObject();
        rubricRow.set("ref", pin(mapper, rubric));
        rubricRow.set("target", pin(mapper, target));
        rubricRow.set("reading", pin(mapper, reading));
        var templateRow = graph.putArray("templates").addObject();
        templateRow.set("ref", pin(mapper, template));
        templateRow.set("target", pin(mapper, target));
        templateRow.set("reading", pin(mapper, reading));
        templateRow.set("rubric", pin(mapper, rubric));
        templateRow.put("generatorVersion", "test-generator");
        var policyRow = graph.putArray("policies").addObject();
        policyRow.set("ref", pin(mapper, UUID.randomUUID()));
        policyRow.put("policyVersion", "test-scheduler").put("configDigest", "1".repeat(64));
        var bundles = templateRow.putArray("bundles");
        for (int i = 0; i < 2; i++) {
            var bundle = bundles.addObject();
            bundle.set("ref", pin(mapper, UUID.randomUUID()));
            bundle.putArray("options").addObject().set("target", pin(mapper, target));
        }
        tx.executeWithoutResult(
                status -> {
                    drafts.insertDraft(
                            draft,
                            UUID.randomUUID(),
                            actor,
                            new Create(
                                    UUID.randomUUID(),
                                    fixture.pin(),
                                    "materialize-fixture",
                                    "Synthetic"));
                    authoring.register(draft);
                    jdbc.update(
                            """
INSERT INTO identity_users(id,email,username,full_name,password_hash,role,status,email_verified_at)
VALUES (?,'d1-materialize@example.test','d1_materialize','Synthetic reviewer','synthetic-hash','ADMIN','ACTIVE',now())
""",
                            reviewer);
                    jdbc.update(
                            "INSERT INTO learning_candidate_duties(actor_id,duty) VALUES"
                                    + " (?,'EDITORIAL')",
                            reviewer);
                    for (var row : new ObjectNode[] {targetRow, readingRow, rubricRow, policyRow})
                        review(jdbc, draft, reviewer, row, (ObjectNode) row.path("ref"));
                    for (var bundle : bundles) {
                        var subject = mapper.createObjectNode();
                        subject.set("template", templateRow.path("ref"));
                        subject.set("bundle", bundle.path("ref"));
                        review(jdbc, draft, reviewer, (ObjectNode) bundle, subject);
                    }
                    review(
                            jdbc,
                            draft,
                            reviewer,
                            templateRow,
                            (ObjectNode) templateRow.path("ref"));
                });
        var snapshot = tx.execute(status -> drafts.find(draft, false).orElseThrow());
        var good = plan(graph, "a");
        var receipt = tx.execute(status -> repository.write(snapshot, actor, good));
        assertThat(receipt.members()).isEqualTo(7);
        assertThat(receipt.edges()).isEqualTo(10);
        var replay = tx.execute(status -> repository.write(snapshot, actor, good));
        assertThat(replay).isEqualTo(receipt);
        assertThat(count(jdbc, "learning_d1_materializations")).isEqualTo(1);
        assertThat(count(jdbc, "learning_d1_materialization_seals")).isEqualTo(1);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "UPDATE learning_d1_materialized_items SET body='{}'::jsonb"
                                                + " WHERE materialization_id=?",
                                        receipt.id()))
                .isInstanceOf(DataAccessException.class);

        // V41 tests use the sealed V40 synthetic graph; they do not assert full service or corpus
        // closure.
        var candidateRepo = new JdbcD1CandidateValidationRepository(jdbc);
        var candidateCodec = new JacksonD1CandidateValidationCodec();
        var editorial = new JdbcD1EditorialRepository(jdbc, mapper);
        UUID rightsActor = UUID.randomUUID(), validator = UUID.randomUUID();
        UUID rightsId = UUID.randomUUID();
        var rights =
                new D1Editorial.RightsDecision(
                        rightsId,
                        draft,
                        1,
                        snapshot.reservedReleaseId(),
                        good.pins(),
                        "CLEARED",
                        true,
                        rightsActor,
                        null,
                        true);
        tx.executeWithoutResult(
                status -> {
                    candidateActor(jdbc, rightsActor, "rights", "RIGHTS");
                    candidateActor(jdbc, validator, "validation", "REHEARSAL");
                    jdbc.update(
                            "INSERT INTO learning_candidate_duties(actor_id,duty) VALUES"
                                    + " (?,'REHEARSAL')",
                            reviewer);
                    editorial.insertRights(rights, "synthetic rights only");
                });
        var media =
                new D1MediaEvidence.Result(
                        draft,
                        1,
                        1,
                        4,
                        0,
                        List.of(),
                        false,
                        new D1MediaEvidence.Snapshot(
                                draft,
                                1,
                                snapshot.dependency(),
                                UUID.randomUUID(),
                                "f".repeat(64),
                                0,
                                0,
                                List.of(
                                        new D1MediaEvidence.Asset(
                                                UUID.randomUUID(),
                                                1,
                                                "MP3",
                                                "b".repeat(64),
                                                4,
                                                UUID.randomUUID(),
                                                true))));
        var payload = candidateCodec.report(snapshot, good, media, rights);
        var report =
                new D1CandidateValidation.Report(
                        UUID.randomUUID(), draft, 1, receipt.id(), rightsId, actor, payload);
        tx.executeWithoutResult(status -> candidateRepo.insert(report));
        var persisted = tx.execute(status -> candidateRepo.latest(draft).orElseThrow());
        assertThat(persisted).isEqualTo(report);
        UUID forbiddenId = UUID.randomUUID();
        var forbidden =
                new D1CandidateValidation.Decision(
                        forbiddenId,
                        draft,
                        report.id(),
                        reviewer,
                        D1CandidateValidation.Result.APPROVED,
                        candidateCodec.approve(report, forbiddenId, reviewer),
                        null);
        assertThatThrownBy(
                        () ->
                                tx.executeWithoutResult(
                                        status ->
                                                candidateRepo.insertDecision(
                                                        forbidden, "editorial actor")))
                .isInstanceOf(DataAccessException.class);
        UUID approvedId = UUID.randomUUID();
        var approval =
                new D1CandidateValidation.Decision(
                        approvedId,
                        draft,
                        report.id(),
                        validator,
                        D1CandidateValidation.Result.APPROVED,
                        candidateCodec.approve(report, approvedId, validator),
                        null);
        tx.executeWithoutResult(
                status -> candidateRepo.insertDecision(approval, "synthetic validation only"));
        var stale =
                new D1CandidateValidation.Decision(
                        UUID.randomUUID(),
                        draft,
                        report.id(),
                        validator,
                        D1CandidateValidation.Result.REJECTED,
                        null,
                        null);
        assertThatThrownBy(
                        () ->
                                tx.executeWithoutResult(
                                        status -> candidateRepo.insertDecision(stale, "stale CAS")))
                .isInstanceOf(DataAccessException.class);
        var rejected =
                new D1CandidateValidation.Decision(
                        UUID.randomUUID(),
                        draft,
                        report.id(),
                        validator,
                        D1CandidateValidation.Result.REJECTED,
                        null,
                        approvedId);
        tx.executeWithoutResult(
                status -> candidateRepo.insertDecision(rejected, "synthetic rejection"));
        var latestDecision =
                tx.execute(status -> candidateRepo.latestDecision(report.id()).orElseThrow());
        assertThat(latestDecision).isEqualTo(rejected);
        var restricted =
                new D1Editorial.RightsDecision(
                        UUID.randomUUID(),
                        draft,
                        1,
                        snapshot.reservedReleaseId(),
                        good.pins(),
                        "RESTRICTED",
                        false,
                        rightsActor,
                        rightsId,
                        true);
        tx.executeWithoutResult(
                status -> editorial.insertRights(restricted, "synthetic revocation"));
        var revoked =
                new D1CandidateValidation.Decision(
                        UUID.randomUUID(),
                        draft,
                        report.id(),
                        validator,
                        D1CandidateValidation.Result.REJECTED,
                        null,
                        rejected.id());
        assertThatThrownBy(
                        () ->
                                tx.executeWithoutResult(
                                        status ->
                                                candidateRepo.insertDecision(
                                                        revoked, "revoked rights")))
                .isInstanceOf(DataAccessException.class);
        assertThat(count(jdbc, "learning_d1_candidate_validation_reports")).isEqualTo(1);
        assertThat(count(jdbc, "learning_d1_candidate_validation_decisions")).isEqualTo(2);
        assertThatThrownBy(() -> candidateCodec.report(snapshot, good, media, restricted))
                .isInstanceOf(LearningValidationException.class);

        readingRow.set("target", pin(mapper, UUID.randomUUID()));
        var altered = plan(graph, "b");
        assertThatThrownBy(() -> tx.execute(status -> repository.write(snapshot, actor, altered)))
                .isInstanceOf(LearningValidationException.class);
        tx.executeWithoutResult(
                status ->
                        review(
                                jdbc,
                                draft,
                                reviewer,
                                readingRow,
                                (ObjectNode) readingRow.path("ref")));
        var broken = plan(graph, "b");
        assertThatThrownBy(() -> tx.execute(status -> repository.write(snapshot, actor, broken)))
                .isInstanceOf(DataAccessException.class);
        assertThat(count(jdbc, "learning_d1_materializations")).isEqualTo(1);
        assertThat(count(jdbc, "learning_d1_materialized_items")).isEqualTo(7);
        assertThat(count(jdbc, "learning_d1_materialized_edges")).isEqualTo(10);
        readingRow.set("target", pin(mapper, target));
        targetRow.set("word", pin(mapper, fixture.wordB()));
        tx.executeWithoutResult(
                status -> {
                    review(jdbc, draft, reviewer, readingRow, (ObjectNode) readingRow.path("ref"));
                    review(jdbc, draft, reviewer, targetRow, (ObjectNode) targetRow.path("ref"));
                });
        var collision = plan(graph, "e");
        assertThatThrownBy(() -> tx.execute(status -> repository.write(snapshot, actor, collision)))
                .isInstanceOf(LearningValidationException.class);
        assertThat(count(jdbc, "learning_d1_materializations")).isEqualTo(1);
        assertThat(count(jdbc, "learning_targets")).isEqualTo(1);
    }

    private static void candidateActor(JdbcTemplate jdbc, UUID actor, String suffix, String duty) {
        jdbc.update(
                """
INSERT INTO identity_users(id,email,username,full_name,password_hash,role,status,email_verified_at)
VALUES (?,?,?,'Synthetic candidate actor','synthetic-hash','ADMIN','ACTIVE',now())
""",
                actor,
                "d1-" + suffix + "@example.test",
                "d1_" + suffix);
        jdbc.update(
                "INSERT INTO learning_candidate_duties(actor_id,duty) VALUES (?,?)", actor, duty);
    }

    private static ObjectNode pin(ObjectMapper mapper, UUID id) {
        return mapper.createObjectNode().put("id", id.toString()).put("revision", 1);
    }

    private static Plan plan(ObjectNode graph, String prefix) {
        return new Plan(
                new DraftPins(prefix.repeat(64), CONTEXT, REVIEW),
                D1CanonicalJson.canonical(graph));
    }

    private static long count(JdbcTemplate jdbc, String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private static void review(
            JdbcTemplate jdbc, UUID draft, UUID reviewer, ObjectNode row, ObjectNode subject) {
        UUID id = UUID.randomUUID();
        row.remove("review");
        jdbc.update(
                """
INSERT INTO learning_d1_item_reviews(id,draft_id,draft_version,subject_key,subject,body_digest,
 context_digest,reviewer_id,decision,review_digest,evidence_ref)
VALUES (?,?,1,?,?::jsonb,?,?,?,'APPROVED',?,'synthetic repository test')
""",
                id,
                draft,
                D1CanonicalJson.digest(subject),
                D1CanonicalJson.canonical(subject),
                D1CanonicalJson.digest(row),
                CONTEXT,
                reviewer,
                REVIEW);
        row.putObject("review").put("reviewId", id.toString()).put("reviewDigest", REVIEW);
    }
}
