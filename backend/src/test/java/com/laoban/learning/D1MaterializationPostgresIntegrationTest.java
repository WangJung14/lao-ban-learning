package com.laoban.learning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.laoban.learning.domain.AuthoringDraft.Create;
import com.laoban.learning.domain.D1Editorial.DraftPins;
import com.laoban.learning.domain.D1Materialization.Plan;
import com.laoban.learning.domain.LearningValidationException;
import com.laoban.learning.infrastructure.json.D1CanonicalJson;
import com.laoban.learning.infrastructure.persistence.JdbcD1AuthoringRepository;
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
        var rubricRow = graph.putArray("rubrics").addObject();
        rubricRow.set("ref", pin(mapper, rubric));
        rubricRow.set("target", pin(mapper, target));
        rubricRow.set("reading", pin(mapper, reading));
        var templateRow = graph.putArray("templates").addObject();
        templateRow.set("ref", pin(mapper, template));
        templateRow.set("target", pin(mapper, target));
        templateRow.set("reading", pin(mapper, reading));
        templateRow.set("rubric", pin(mapper, rubric));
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
                    for (var row : new ObjectNode[] {targetRow, readingRow, rubricRow})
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
        assertThat(receipt.members()).isEqualTo(6);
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
        assertThat(count(jdbc, "learning_d1_materialized_items")).isEqualTo(6);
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
