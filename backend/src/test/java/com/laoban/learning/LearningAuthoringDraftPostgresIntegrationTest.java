package com.laoban.learning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.catalog.infrastructure.persistence.JdbcReleaseSearchProjection;
import com.laoban.learning.application.service.LearningAuthoringDraftServiceImpl;
import com.laoban.learning.application.service.LearningCandidateEvidenceServiceImpl;
import com.laoban.learning.domain.AuthoringDraft.Actor;
import com.laoban.learning.domain.AuthoringDraft.Apply;
import com.laoban.learning.domain.AuthoringDraft.CatalogPin;
import com.laoban.learning.domain.AuthoringDraft.Change;
import com.laoban.learning.domain.AuthoringDraft.Create;
import com.laoban.learning.domain.AuthoringDraft.Operation;
import com.laoban.learning.domain.AuthoringDraft.Ref;
import com.laoban.learning.domain.AuthoringDraft.Selection;
import com.laoban.learning.domain.CandidateEvidence;
import com.laoban.learning.domain.LearningValidationException;
import com.laoban.learning.infrastructure.persistence.JdbcLearningAuthoringDraftRepository;
import com.laoban.learning.infrastructure.persistence.JdbcLearningCandidateEvidenceRepository;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Synthetic only; real catalog data and release authorization are not exercised here. */
@Testcontainers
class LearningAuthoringDraftPostgresIntegrationTest {
    @Container
    static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>("postgres:17-alpine");

    private static final String HASH = "a".repeat(64);

    record Fixture(Actor actor, CatalogPin pin, UUID wordA, UUID wordB, Ref cardA, Ref cardB) {}

    @Test
    void upgradeAndAtomicApplyReplayConcurrencyAndAuthorization() throws Exception {
        var source =
                new DriverManagerDataSource(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword());
        Flyway.configure()
                .dataSource(source)
                .locations("classpath:db/migration")
                .target("32")
                .load()
                .migrate();
        var latest =
                Flyway.configure().dataSource(source).locations("classpath:db/migration").load();
        latest.migrate();
        latest.validate();
        assertThat(latest.info().current().getVersion().getVersion()).isEqualTo("40");

        var jdbc = new JdbcTemplate(source);
        var tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        tx.setTimeout(30);
        Fixture fixture = tx.execute(status -> seed(jdbc));
        var service =
                new LearningAuthoringDraftServiceImpl(
                        new JdbcLearningAuthoringDraftRepository(jdbc));

        var create =
                new Create(UUID.randomUUID(), fixture.pin(), "candidate-1", "Synthetic fixture");
        var opened = tx.execute(status -> service.create(fixture.actor(), create));
        assertThat(opened.version()).isEqualTo(1);
        var replay = tx.execute(status -> service.create(fixture.actor(), create));
        assertThat(replay.draftId()).isEqualTo(opened.draftId());
        assertThat(replay.replayed()).isTrue();
        assertThatThrownBy(
                        () ->
                                tx.execute(
                                        status ->
                                                service.create(
                                                        fixture.actor(),
                                                        new Create(
                                                                create.requestId(),
                                                                fixture.pin(),
                                                                "candidate-2",
                                                                "Changed payload"))))
                .isInstanceOf(LearningValidationException.class)
                .hasMessageContaining("different payload");

        UUID draft = opened.draftId();
        Change addA =
                new Change(
                        fixture.wordA(),
                        Operation.ADD,
                        null,
                        new Selection(fixture.cardA(), List.of()));
        Change addB =
                new Change(
                        fixture.wordB(),
                        Operation.ADD,
                        null,
                        new Selection(fixture.cardB(), List.of()));
        Change wrongB =
                new Change(
                        fixture.wordB(),
                        Operation.ADD,
                        null,
                        new Selection(fixture.cardA(), List.of()));
        var invalid = new Apply(draft, UUID.randomUUID(), 1, List.of(addA, wrongB));
        assertThatThrownBy(() -> tx.execute(status -> service.apply(fixture.actor(), invalid)))
                .isInstanceOf(LearningValidationException.class);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM learning_authoring_words WHERE draft_id=?",
                                Long.class,
                                draft))
                .isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT row_version FROM learning_authoring_drafts WHERE id=?",
                                Long.class,
                                draft))
                .isEqualTo(1L);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM learning_authoring_receipts WHERE"
                                        + " request_id=?",
                                Long.class,
                                invalid.requestId()))
                .isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM content_audit_logs WHERE entity_id=?",
                                Long.class,
                                draft))
                .isEqualTo(1L);

        var first = new Apply(draft, UUID.randomUUID(), 1, List.of(addA));
        var second = new Apply(draft, UUID.randomUUID(), 1, List.of(addB));
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        String firstResult;
        String secondResult;
        try {
            var f = executor.submit(() -> race(tx, service, fixture.actor(), first, ready, start));
            var s = executor.submit(() -> race(tx, service, fixture.actor(), second, ready, start));
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            firstResult = f.get(40, TimeUnit.SECONDS);
            secondResult = s.get(40, TimeUnit.SECONDS);
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
        assertThat(List.of(firstResult, secondResult))
                .containsExactlyInAnyOrder("OK", "STALE_DRAFT_VERSION");
        Apply winner = firstResult.equals("OK") ? first : second;
        var applyReplay = tx.execute(status -> service.apply(fixture.actor(), winner));
        assertThat(applyReplay.replayed()).isTrue();
        assertThat(applyReplay.version()).isEqualTo(2);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM learning_authoring_words WHERE draft_id=?",
                                Long.class,
                                draft))
                .isEqualTo(1L);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM content_audit_logs WHERE entity_id=?",
                                Long.class,
                                draft))
                .isEqualTo(2L);

        var diagnostic = tx.execute(status -> service.diagnose(fixture.actor(), draft, 2));
        assertThat(diagnostic.coverage().catalogWords()).isEqualTo(2);
        assertThat(diagnostic.coverage().boundWords()).isEqualTo(1);
        assertThat(diagnostic.publicationEligible()).isFalse();
        var page = tx.execute(status -> service.list(fixture.actor(), draft, 2, null, 100));
        assertThat(page).hasSize(1);
        assertThatThrownBy(
                        () ->
                                tx.execute(
                                        status ->
                                                service.list(fixture.actor(), draft, 1, null, 100)))
                .isInstanceOf(LearningValidationException.class)
                .hasMessageContaining("fresh draft");

        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "UPDATE learning_authoring_drafts SET"
                                                + " closed_at=now(),row_version=row_version+1 WHERE"
                                                + " id=?",
                                        draft))
                .isInstanceOf(DataAccessException.class);
        var evidenceService =
                new LearningCandidateEvidenceServiceImpl(
                        new JdbcLearningAuthoringDraftRepository(jdbc),
                        new JdbcLearningCandidateEvidenceRepository(jdbc));
        var validation = new CandidateEvidence.Validate(draft, UUID.randomUUID(), 2);
        var result = tx.execute(status -> evidenceService.validate(fixture.actor(), validation));
        var report =
                tx.execute(
                        status -> evidenceService.getReport(fixture.actor(), draft, result.id()));
        assertThat(report.snapshot().databaseChecksPass()).isFalse();
        assertThat(report.snapshot().counts().missingAudio()).isEqualTo(1);
        assertThat(report.snapshot().counts().missingStroke()).isEqualTo(1);
        assertThat(result.distributionAuthorized()).isFalse();
        var evidenceReplay =
                tx.execute(status -> evidenceService.validate(fixture.actor(), validation));
        assertThat(evidenceReplay.id()).isEqualTo(result.id());
        assertThat(evidenceReplay.replayed()).isTrue();
        jdbc.update(
                "INSERT INTO learning_candidate_duties(actor_id,duty) VALUES (?,'EDITORIAL')",
                fixture.actor().userId());
        var selfReview =
                new CandidateEvidence.Review(
                        draft,
                        UUID.randomUUID(),
                        2,
                        result.id(),
                        CandidateEvidence.Duty.EDITORIAL,
                        null,
                        true,
                        "synthetic test");
        assertThatThrownBy(
                        () ->
                                tx.execute(
                                        status ->
                                                evidenceService.review(
                                                        fixture.actor(), selfReview)))
                .isInstanceOf(LearningValidationException.class)
                .hasMessageContaining("editor");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM learning_candidate_decisions WHERE"
                                        + " draft_id=?",
                                Long.class,
                                draft))
                .isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM learning_candidate_activation_events WHERE"
                                        + " draft_id=?",
                                Long.class,
                                draft))
                .isZero();
        jdbc.update("UPDATE identity_users SET role='USER' WHERE id=?", fixture.actor().userId());
        assertThatThrownBy(() -> tx.execute(status -> service.apply(fixture.actor(), winner)))
                .isInstanceOf(LearningValidationException.class)
                .hasMessageContaining("active admin");
    }

    private static String race(
            TransactionTemplate tx,
            LearningAuthoringDraftServiceImpl service,
            Actor actor,
            Apply command,
            CountDownLatch ready,
            CountDownLatch start)
            throws InterruptedException {
        ready.countDown();
        if (!start.await(10, TimeUnit.SECONDS))
            throw new IllegalStateException("race start timeout");
        try {
            tx.execute(status -> service.apply(actor, command));
            return "OK";
        } catch (LearningValidationException exception) {
            return exception.code();
        }
    }

    static Fixture seed(JdbcTemplate jdbc) {
        return seed(jdbc, null, true);
    }

    static Fixture seed(JdbcTemplate jdbc, java.util.function.BiConsumer<UUID, UUID> beforeSeal) {
        return seed(jdbc, beforeSeal, true);
    }

    static Fixture seed(
            JdbcTemplate jdbc,
            java.util.function.BiConsumer<UUID, UUID> beforeSeal,
            boolean legacyA) {
        UUID actor = UUID.randomUUID(), session = UUID.randomUUID(), token = UUID.randomUUID();
        UUID curriculum = UUID.randomUUID(), level = UUID.randomUUID(), release = UUID.randomUUID();
        UUID wordA = UUID.randomUUID(), wordB = UUID.randomUUID();
        jdbc.update(
                """
INSERT INTO identity_users(id,email,username,full_name,password_hash,role,status,email_verified_at)
VALUES (?,'batch02-synthetic@example.test','batch02_synthetic','Batch 02 Fixture',
        'synthetic-password-hash','ADMIN','ACTIVE',now())
""",
                actor);
        jdbc.update(
                """
INSERT INTO identity_sessions(id,user_id,access_token_id,created_at,access_expires_at,refresh_expires_at)
VALUES (?,?,?,now(),now()+interval '1 hour',now()+interval '1 day')
""",
                session,
                actor,
                token);
        jdbc.update(
                "INSERT INTO curriculums(id,name,version) VALUES (?,'Batch 02 Synthetic','1')",
                curriculum);
        jdbc.update(
                "INSERT INTO levels(id,curriculum_id,name,description,sort_order) VALUES"
                        + " (?,?,'Synthetic','',0)",
                level,
                curriculum);
        jdbc.update(
                "INSERT INTO catalog_releases(id,level_id,version,status) VALUES"
                        + " (?,?,'fixture-1','DRAFT')",
                release,
                level);
        jdbc.update(
                """
                INSERT INTO content_level_drafts(release_id,level_id,name,description,sort_order)
                VALUES (?,?,'Synthetic','',0)
                """,
                release,
                level);
        jdbc.update(
                """
INSERT INTO published_level_snapshots(release_id,level_id,curriculum_id,name,description,sort_order)
VALUES (?,?,?,'Synthetic','',0)
""",
                release,
                level,
                curriculum);
        Ref cardA =
                seedWord(
                        jdbc,
                        actor,
                        release,
                        wordA,
                        "你",
                        beforeSeal == null ? "ni3" : "nǐ",
                        "ban",
                        legacyA);
        Ref cardB = seedWord(jdbc, actor, release, wordB, "好", "hao3", "tot", true);
        if (beforeSeal != null) beforeSeal.accept(actor, wordA);
        jdbc.update(
                """
INSERT INTO catalog_release_seals(release_id,schema_version,content_digest,policy_version,
    kind,sealed_by,word_count,character_count,link_count)
VALUES (?,1,?,1,'MANAGED',?,2,0,0)
""",
                release,
                HASH,
                actor);
        jdbc.update(
                """
INSERT INTO release_distribution_decisions(id,release_id,content_digest,status,offline_allowed,
    evidence_reference,reason,actor_id)
VALUES (?,?,?,'CLEARED',false,'synthetic fixture','synthetic test only',?)
""",
                UUID.randomUUID(),
                release,
                HASH,
                actor);
        jdbc.update("UPDATE content_level_drafts SET closed_at=now() WHERE release_id=?", release);
        new JdbcReleaseSearchProjection(jdbc, new ObjectMapper()).buildProjection(release);
        jdbc.update("UPDATE catalog_releases SET status='PUBLISHED' WHERE id=?", release);
        return new Fixture(
                new Actor(actor, session, token),
                new CatalogPin(level, release, HASH),
                wordA,
                wordB,
                cardA,
                cardB);
    }

    private static Ref seedWord(
            JdbcTemplate jdbc,
            UUID actor,
            UUID release,
            UUID word,
            String hanzi,
            String pinyin,
            String gloss,
            boolean legacy) {
        UUID target = UUID.randomUUID(), rubric = UUID.randomUUID(), card = UUID.randomUUID();
        UUID policy = UUID.randomUUID();
        jdbc.update("INSERT INTO words(id) VALUES (?)", word);
        jdbc.update(
                """
                INSERT INTO word_revisions(word_id,revision_no,hanzi,pinyin,meaning_vi,
                    search_hanzi,search_pinyin,search_meaning,created_by)
                VALUES (?,1,?,?,?,?,?,?,?)
                """,
                word,
                hanzi,
                pinyin,
                gloss,
                hanzi,
                pinyin,
                gloss,
                actor);
        jdbc.update(
                "INSERT INTO release_words(release_id,word_id,revision_no) VALUES (?,?,1)",
                release,
                word);
        if (!legacy) return null;
        jdbc.update(
                "INSERT INTO learning_targets(id,word_id,target_code,created_by) VALUES"
                        + " (?,?,'primary',?)",
                target,
                word,
                actor);
        jdbc.update(
                """
INSERT INTO learning_target_revisions(target_id,revision_no,word_id,word_revision_no,
    sense_gloss_vi,canonical_reading,provenance_ref,semantic_digest,created_by)
VALUES (?,1,?,1,?,?,'synthetic fixture',?,?)
""",
                target,
                word,
                gloss,
                pinyin,
                HASH,
                actor);
        jdbc.update(
                """
                INSERT INTO learning_rubrics(id,target_id,question_kind,created_by)
                VALUES (?,?,'HANZI_TO_MEANING',?)
                """,
                rubric,
                target,
                actor);
        jdbc.update(
                """
INSERT INTO learning_rubric_revisions(rubric_id,revision_no,target_id,target_revision_no,
    question_kind,normalization_version,accepted_answers,options_bundle,semantic_digest,created_by)
VALUES (?,1,?,1,'HANZI_TO_MEANING','PINYIN_CORE_V1',
    jsonb_build_array(CAST(? AS text)),jsonb_build_array(CAST(? AS text),'other'),?,?)
""",
                rubric,
                target,
                gloss,
                gloss,
                HASH,
                actor);
        jdbc.update(
                """
INSERT INTO learning_review_policies(policy_id,revision_no,algorithm_name,library_pin,
    target_retention,policy_schema_version,policy_document,semantic_digest,created_by)
VALUES (?,1,'FSRS-6','ts-fsrs@5.4.2',0.90,'fixture-only','{}'::jsonb,?,?)
""",
                policy,
                HASH,
                actor);
        jdbc.update(
                """
                INSERT INTO learning_card_definitions(id,target_id,direction_code,created_by)
                VALUES (?,?,'RECOGNIZE_MEANING',?)
                """,
                card,
                target,
                actor);
        jdbc.update(
                """
INSERT INTO learning_card_versions(card_id,semantic_version,target_id,target_revision_no,
    rubric_id,rubric_revision_no,review_policy_id,review_policy_revision_no,semantic_digest,created_by)
VALUES (?,1,?,1,?,1,?,1,?,?)
""",
                card,
                target,
                rubric,
                policy,
                HASH,
                actor);
        return new Ref(card, 1);
    }
}
