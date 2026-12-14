package com.laoban.learning;

import static com.laoban.learning.D1MaterializationPostgresIntegrationTest.candidateActor;
import static com.laoban.learning.D1MaterializationPostgresIntegrationTest.count;
import static com.laoban.learning.D1MaterializationPostgresIntegrationTest.pin;
import static com.laoban.learning.D1MaterializationPostgresIntegrationTest.plan;
import static com.laoban.learning.D1MaterializationPostgresIntegrationTest.review;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.laoban.learning.application.port.in.D1MediaIntegrityService;
import com.laoban.learning.application.port.out.D1AuthoringCodec;
import com.laoban.learning.application.port.out.D1EditorialCodec;
import com.laoban.learning.application.port.out.D1MediaEvidenceRepository;
import com.laoban.learning.application.service.D1AuthoringServiceImpl;
import com.laoban.learning.domain.AuthoringDraft.Actor;
import com.laoban.learning.domain.AuthoringDraft.Create;
import com.laoban.learning.domain.AuthoringDraft.Snapshot;
import com.laoban.learning.domain.D1CandidatePublication;
import com.laoban.learning.domain.D1CandidatePublication.Action;
import com.laoban.learning.domain.D1CandidatePublication.Command;
import com.laoban.learning.domain.D1CandidateValidation;
import com.laoban.learning.domain.D1Editorial;
import com.laoban.learning.domain.D1Materialization.Plan;
import com.laoban.learning.domain.D1MediaEvidence;
import com.laoban.learning.domain.LearningValidationException;
import com.laoban.learning.infrastructure.json.JacksonD1CandidateValidationCodec;
import com.laoban.learning.infrastructure.persistence.JdbcD1AuthoringRepository;
import com.laoban.learning.infrastructure.persistence.JdbcD1CandidatePublicationRepository;
import com.laoban.learning.infrastructure.persistence.JdbcD1CandidateValidationRepository;
import com.laoban.learning.infrastructure.persistence.JdbcD1EditorialRepository;
import com.laoban.learning.infrastructure.persistence.JdbcD1MaterializationRepository;
import com.laoban.learning.infrastructure.persistence.JdbcLearningAuthoringDraftRepository;
import com.laoban.learning.infrastructure.persistence.JdbcLearningCandidateEvidenceRepository;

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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Actual PG transaction/service boundary, with synthetic semantic and media evidence ports. */
@Testcontainers
class D1CandidatePublicationPostgresIntegrationTest {
    @Container
    static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>("postgres:17-alpine");

    @Test
    void publishRollbackReplayRaceAndOutboxFailureAreAtomic() throws Exception {
        var source =
                new DriverManagerDataSource(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword());
        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
        var jdbc = new JdbcTemplate(source);
        var manager = new DataSourceTransactionManager(source);
        var tx = new TransactionTemplate(manager);
        var fixture =
                tx.execute(
                        status ->
                                LearningAuthoringDraftPostgresIntegrationTest.seed(
                                        jdbc, null, false));
        var mapper = new ObjectMapper();
        var drafts = new JdbcLearningAuthoringDraftRepository(jdbc);
        var items = new JdbcD1AuthoringRepository(jdbc);
        var editorial = new JdbcD1EditorialRepository(jdbc, mapper);
        var materialization = new JdbcD1MaterializationRepository(jdbc);
        var validation = new JdbcD1CandidateValidationRepository(jdbc);
        var publication = new JdbcD1CandidatePublicationRepository(jdbc);
        var evidence = new JdbcLearningCandidateEvidenceRepository(jdbc);
        var validationCodec = new JacksonD1CandidateValidationCodec();
        var editorialCodec = mock(D1EditorialCodec.class);
        var media = mock(D1MediaIntegrityService.class);
        var mediaEvidence = mock(D1MediaEvidenceRepository.class);
        var service =
                new D1AuthoringServiceImpl(
                        drafts,
                        items,
                        mock(D1AuthoringCodec.class),
                        editorialCodec,
                        editorial,
                        evidence,
                        media,
                        mediaEvidence,
                        manager,
                        materialization,
                        validation,
                        validationCodec,
                        publication);
        Actor actor = fixture.actor();
        UUID reviewer = UUID.randomUUID(),
                rightsActor = UUID.randomUUID(),
                validator = UUID.randomUUID();
        tx.executeWithoutResult(
                status -> {
                    candidateActor(jdbc, reviewer, "publish_editorial", "EDITORIAL");
                    candidateActor(jdbc, rightsActor, "publish_rights", "RIGHTS");
                    candidateActor(jdbc, validator, "publish_validator", "REHEARSAL");
                    jdbc.update(
                            "INSERT INTO learning_candidate_duties(actor_id,duty) VALUES"
                                + " (?,'REHEARSAL')",
                            actor.userId());
                });

        var a =
                tx.execute(
                        status ->
                                seed(
                                        jdbc,
                                        fixture,
                                        drafts,
                                        items,
                                        editorial,
                                        materialization,
                                        validation,
                                        validationCodec,
                                        reviewer,
                                        rightsActor,
                                        validator,
                                        "a"));
        stub(a, actor, editorialCodec, media, mediaEvidence);
        var command = command(a, null, 0, Action.PUBLISH);

        // Force a failure at the final outbox insert; all prior writes must roll back.
        jdbc.execute(
                """
CREATE FUNCTION fail_candidate_outbox() RETURNS trigger LANGUAGE plpgsql AS $
BEGIN RAISE EXCEPTION 'synthetic outbox failure'; END; $
""");
        jdbc.execute(
                """
CREATE TRIGGER fail_candidate_outbox BEFORE INSERT ON learning_d1_candidate_outbox
 FOR EACH ROW EXECUTE FUNCTION fail_candidate_outbox()
""");
        assertThatThrownBy(() -> service.activateCandidate(actor, a.draft().id(), command))
                .isInstanceOf(DataAccessException.class);
        assertThat(count(jdbc, "learning_d1_candidate_releases")).isZero();
        assertThat(count(jdbc, "learning_d1_candidate_activations")).isZero();
        assertThat(count(jdbc, "learning_d1_candidate_outbox")).isZero();
        assertThat(count(jdbc, "learning_candidate_command_receipts")).isZero();
        var afterFailure = tx.execute(status -> drafts.find(a.draft().id(), false).orElseThrow());
        assertThat(afterFailure.closed()).isFalse();
        jdbc.execute("DROP TRIGGER fail_candidate_outbox ON learning_d1_candidate_outbox");

        var first = service.activateCandidate(actor, a.draft().id(), command);
        assertThat(first.sequence()).isEqualTo(1);
        assertThat(first.distributionAuthorized()).isFalse();
        assertThat(service.activateCandidate(actor, a.draft().id(), command)).isEqualTo(first);
        assertThat(count(jdbc, "learning_d1_candidate_outbox")).isEqualTo(1);

        var b =
                tx.execute(
                        status ->
                                seed(
                                        jdbc,
                                        fixture,
                                        drafts,
                                        items,
                                        editorial,
                                        materialization,
                                        validation,
                                        validationCodec,
                                        reviewer,
                                        rightsActor,
                                        validator,
                                        "b"));
        stub(b, actor, editorialCodec, media, mediaEvidence);
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var f1 =
                    pool.submit(
                            () -> compete(service, actor, b, a.draft().reservedReleaseId(), start));
            var f2 =
                    pool.submit(
                            () -> compete(service, actor, b, a.draft().reservedReleaseId(), start));
            start.countDown();
            assertThat(List.of(f1.get(30, TimeUnit.SECONDS), f2.get(30, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
        }
        assertThat(count(jdbc, "learning_d1_candidate_releases")).isEqualTo(2);
        assertThat(count(jdbc, "learning_d1_candidate_activations")).isEqualTo(2);
        assertThat(count(jdbc, "learning_d1_candidate_outbox")).isEqualTo(2);

        // Rechecking closed history uses the same exact materialization; never inserts a new graph.
        var rollback = command(a, b.draft().reservedReleaseId(), 2, Action.ROLLBACK);
        var back = service.activateCandidate(actor, a.draft().id(), rollback);
        assertThat(back.sequence()).isEqualTo(3);
        assertThat(back.releaseId()).isEqualTo(a.draft().reservedReleaseId());
        assertThat(back.previousReleaseId()).isEqualTo(b.draft().reservedReleaseId());
        assertThat(service.activateCandidate(actor, a.draft().id(), rollback)).isEqualTo(back);
        var active = tx.execute(status -> publication.active(fixture.pin().levelId()));
        assertThat(active).isEqualTo(new D1CandidatePublication.Active(back.releaseId(), 3));
        assertThat(count(jdbc, "learning_d1_materializations")).isEqualTo(2);
        assertThat(count(jdbc, "learning_d1_candidate_outbox")).isEqualTo(3);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM learning_d1_candidate_outbox WHERE"
                                    + " payload->>'distributionAuthorized'='false'",
                                Long.class))
                .isEqualTo(3);

        // A previously sealed candidate can be restricted but never silently re-cleared.
        var old = b.rights();
        var restricted =
                new D1Editorial.RightsDecision(
                        UUID.randomUUID(),
                        old.draftId(),
                        old.version(),
                        old.learningReleaseId(),
                        old.pins(),
                        "RESTRICTED",
                        false,
                        rightsActor,
                        old.id(),
                        true);
        tx.executeWithoutResult(
                status -> editorial.insertRights(restricted, "synthetic revocation after seal"));
        var denied = command(b, a.draft().reservedReleaseId(), 3, Action.ROLLBACK);
        assertThatThrownBy(() -> service.activateCandidate(actor, b.draft().id(), denied))
                .isInstanceOf(LearningValidationException.class);
        var reClear =
                new D1Editorial.RightsDecision(
                        UUID.randomUUID(),
                        old.draftId(),
                        old.version(),
                        old.learningReleaseId(),
                        old.pins(),
                        "CLEARED",
                        true,
                        rightsActor,
                        restricted.id(),
                        true);
        assertThatThrownBy(
                        () ->
                                tx.executeWithoutResult(
                                        status ->
                                                editorial.insertRights(
                                                        reClear, "invalid re-clear")))
                .isInstanceOf(DataAccessException.class);
        assertThat(count(jdbc, "learning_d1_candidate_activations")).isEqualTo(3);
        assertThat(count(jdbc, "learning_d1_candidate_outbox")).isEqualTo(3);
    }

    private static boolean compete(
            D1AuthoringServiceImpl service,
            Actor actor,
            Seed b,
            UUID previous,
            CountDownLatch start)
            throws InterruptedException {
        start.await();
        try {
            service.activateCandidate(
                    actor, b.draft().id(), command(b, previous, 1, Action.PUBLISH));
            return true;
        } catch (LearningValidationException expected) {
            return false;
        }
    }

    private static Command command(Seed seed, UUID active, long sequence, Action action) {
        return new Command(
                UUID.randomUUID(),
                1,
                seed.report().id(),
                seed.report().payload().digest(),
                seed.decision().id(),
                seed.decision().approvalDigest(),
                active,
                sequence,
                action);
    }

    private static void stub(
            Seed seed,
            Actor actor,
            D1EditorialCodec codec,
            D1MediaIntegrityService media,
            D1MediaEvidenceRepository evidence) {
        UUID draft = seed.draft().id();
        when(codec.contextDigest(any())).thenReturn(seed.plan().pins().contextDigest());
        doAnswer(call -> seed.plan())
                .when(codec)
                .materialization(
                        org.mockito.ArgumentMatchers.argThat(
                                s -> s != null && draft.equals(s.id())),
                        any(),
                        any());
        // Each seed installs a draft-specific matcher; the first must remain available for
        // rollback.
        when(media.check(actor, draft, 1)).thenReturn(seed.media());
        when(media.checkHistorical(actor, draft, 1)).thenReturn(seed.media());
        doAnswer(call -> seed.media().snapshot())
                .when(evidence)
                .capture(
                        org.mockito.ArgumentMatchers.argThat(
                                s -> s != null && draft.equals(s.id())));
    }

    private static Seed seed(
            JdbcTemplate jdbc,
            LearningAuthoringDraftPostgresIntegrationTest.Fixture fixture,
            JdbcLearningAuthoringDraftRepository drafts,
            JdbcD1AuthoringRepository items,
            JdbcD1EditorialRepository editorial,
            JdbcD1MaterializationRepository materialization,
            JdbcD1CandidateValidationRepository validation,
            JacksonD1CandidateValidationCodec codec,
            UUID reviewer,
            UUID rightsActor,
            UUID validator,
            String suffix) {
        var mapper = new ObjectMapper();
        UUID draft = UUID.randomUUID(),
                release = UUID.randomUUID(),
                actor = fixture.actor().userId();
        drafts.insertDraft(
                draft,
                release,
                actor,
                new Create(UUID.randomUUID(), fixture.pin(), "candidate-" + suffix, "Synthetic"));
        items.register(draft);
        var snapshot = drafts.find(draft, false).orElseThrow();
        var graph = mapper.createObjectNode();
        UUID target = UUID.randomUUID(), reading = UUID.randomUUID(), rubric = UUID.randomUUID();
        UUID template = UUID.randomUUID();
        var tr = graph.putArray("targets").addObject();
        tr.set("ref", pin(mapper, target));
        tr.set("word", pin(mapper, fixture.wordA()));
        var rd = graph.putArray("readings").addObject();
        rd.set("ref", pin(mapper, reading));
        rd.set("target", pin(mapper, target));
        rd.put("normalizationVersion", "synthetic");
        var rb = graph.putArray("rubrics").addObject();
        rb.set("ref", pin(mapper, rubric));
        rb.set("target", pin(mapper, target));
        rb.set("reading", pin(mapper, reading));
        var tpl = graph.putArray("templates").addObject();
        tpl.set("ref", pin(mapper, template));
        tpl.set("target", pin(mapper, target));
        tpl.set("reading", pin(mapper, reading));
        tpl.set("rubric", pin(mapper, rubric));
        tpl.put("generatorVersion", "synthetic");
        var pol = graph.putArray("policies").addObject();
        pol.set("ref", pin(mapper, UUID.randomUUID()));
        pol.put("policyVersion", "synthetic").put("configDigest", "1".repeat(64));
        for (var row : new ObjectNode[] {tr, rd, rb, pol})
            review(jdbc, draft, reviewer, row, (ObjectNode) row.path("ref"));
        var bundle = tpl.putArray("bundles").addObject();
        bundle.set("ref", pin(mapper, UUID.randomUUID()));
        bundle.putArray("options").addObject().set("target", pin(mapper, target));
        var subject = mapper.createObjectNode();
        subject.set("template", tpl.path("ref"));
        subject.set("bundle", bundle.path("ref"));
        review(jdbc, draft, reviewer, bundle, subject);
        review(jdbc, draft, reviewer, tpl, (ObjectNode) tpl.path("ref"));
        Plan plan = plan(graph, suffix);
        var materialized = materialization.write(snapshot, actor, plan);
        var rights =
                new D1Editorial.RightsDecision(
                        UUID.randomUUID(),
                        draft,
                        1,
                        release,
                        plan.pins(),
                        "CLEARED",
                        true,
                        rightsActor,
                        null,
                        true);
        editorial.insertRights(rights, "synthetic only");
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
                                fixture.pin(),
                                UUID.randomUUID(),
                                "f".repeat(64),
                                0,
                                0,
                                List.of(
                                        new D1MediaEvidence.Asset(
                                                UUID.randomUUID(),
                                                1,
                                                "MP3",
                                                "a".repeat(64),
                                                4,
                                                UUID.randomUUID(),
                                                true))));
        var report =
                new D1CandidateValidation.Report(
                        UUID.randomUUID(),
                        draft,
                        1,
                        materialized.id(),
                        rights.id(),
                        actor,
                        codec.report(snapshot, plan, media, rights));
        validation.insert(report);
        UUID id = UUID.randomUUID();
        var decision =
                new D1CandidateValidation.Decision(
                        id,
                        draft,
                        report.id(),
                        validator,
                        D1CandidateValidation.Result.APPROVED,
                        codec.approve(report, id, validator),
                        null);
        validation.insertDecision(decision, "synthetic only");
        return new Seed(snapshot, plan, media, rights, report, decision);
    }

    private record Seed(
            Snapshot draft,
            Plan plan,
            D1MediaEvidence.Result media,
            D1Editorial.RightsDecision rights,
            D1CandidateValidation.Report report,
            D1CandidateValidation.Decision decision) {}
}
