package com.laoban.learning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.learning.application.service.D1AudioAttestationServiceImpl;
import com.laoban.learning.domain.AuthoringDraft.Actor;
import com.laoban.learning.domain.AuthoringDraft.Create;
import com.laoban.learning.domain.D1AudioAttestation.Command;
import com.laoban.learning.domain.D1AudioAttestation.Decision;
import com.laoban.learning.domain.D1Authoring.Collection;
import com.laoban.learning.domain.D1Authoring.Item;
import com.laoban.learning.domain.D1Authoring.Ref;
import com.laoban.learning.domain.LearningValidationException;
import com.laoban.learning.infrastructure.json.D1CanonicalJson;
import com.laoban.learning.infrastructure.persistence.JdbcD1AudioAttestationRepository;
import com.laoban.learning.infrastructure.persistence.JdbcD1AuthoringRepository;
import com.laoban.learning.infrastructure.persistence.JdbcD1EditorialRepository;
import com.laoban.learning.infrastructure.persistence.JdbcLearningAuthoringDraftRepository;
import com.laoban.learning.infrastructure.persistence.JdbcLearningCandidateEvidenceRepository;
import com.laoban.media.application.port.out.MediaStorage;
import com.laoban.media.application.service.MediaObjectIntegrityServiceImpl;
import com.laoban.media.domain.MediaFormat;
import com.laoban.media.domain.StorageKey;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;

/** Synthetic byte and decision tests; not language signoff or real corpus evidence. */
@Testcontainers
class D1AudioAttestationPostgresIntegrationTest {
    @Container
    static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>("postgres:17-alpine");

    @Test
    @SuppressWarnings("unchecked")
    void independentDecisionSurvivesUnrelatedEditButNotRejectionOrAssetRevocation()
            throws Exception {
        var source =
                new DriverManagerDataSource(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword());
        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
        var jdbc = new JdbcTemplate(source);
        var manager = new DataSourceTransactionManager(source);
        var tx = new TransactionTemplate(manager);
        var mapper = new ObjectMapper();
        UUID asset = UUID.randomUUID(), association = UUID.randomUUID(), object = UUID.randomUUID();
        byte[] bytes = {1, 2, 3, 4};
        String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        var fixture =
                tx.execute(
                        status ->
                                LearningAuthoringDraftPostgresIntegrationTest.seed(
                                        jdbc,
                                        (actor, word) ->
                                                seedAudio(
                                                        jdbc,
                                                        actor,
                                                        word,
                                                        object,
                                                        asset,
                                                        association,
                                                        sha,
                                                        bytes.length)));
        var owner = fixture.actor();
        var drafts = new JdbcLearningAuthoringDraftRepository(jdbc);
        var items = new JdbcD1AuthoringRepository(jdbc);
        var editorial = new JdbcD1EditorialRepository(jdbc, mapper);
        var ledger = new JdbcD1AudioAttestationRepository(jdbc);
        var evidence = new JdbcLearningCandidateEvidenceRepository(jdbc);
        UUID draft = UUID.randomUUID(), reading = UUID.randomUUID(), target = UUID.randomUUID();
        var body = mapper.createObjectNode();
        body.putObject("ref").put("id", reading.toString()).put("revision", 1);
        body.putObject("target").put("id", target.toString()).put("revision", 1);
        body.putObject("word").put("id", fixture.wordA().toString()).put("revision", 1);
        body.put("role", "LEXICAL").putNull("context").put("displayPinyin", "nǐ");
        body.putArray("syllables").addObject().put("base", "ni").put("tone", 3).put("erhua", false);
        body.putArray("occurrences");
        body.put("normalizationVersion", "PINYIN_CONTEXT_V2_CANDIDATE");
        body.putArray("alignment").addObject().put("syllableIndex", 0).putArray("positions").add(0);
        String readingDigest = D1CanonicalJson.digest(body);
        var reviewer = tx.execute(status -> reviewer(jdbc));
        tx.executeWithoutResult(
                status -> {
                    drafts.insertDraft(
                            draft,
                            UUID.randomUUID(),
                            owner.userId(),
                            new Create(
                                    UUID.randomUUID(),
                                    fixture.pin(),
                                    "audio-fixture",
                                    "Synthetic"));
                    items.register(draft);
                    items.insert(
                            draft,
                            owner.userId(),
                            new Item(
                                    Collection.readings,
                                    new Ref(reading, 1),
                                    D1CanonicalJson.canonical(body),
                                    readingDigest));
                    assertThat(drafts.advance(draft, 1)).isTrue();
                    jdbc.update(
                            "INSERT INTO learning_candidate_duties(actor_id,duty) VALUES"
                                    + " (?,'EDITORIAL')",
                            owner.userId());
                });
        long rowVersion =
                jdbc.queryForObject(
                        "SELECT row_version FROM media_assets WHERE id=?", Long.class, asset);
        var provider = (ObjectProvider<MediaStorage>) mock(ObjectProvider.class);
        var storage = mock(MediaStorage.class);
        when(provider.getIfAvailable()).thenReturn(storage);
        var key = new StorageKey(MediaFormat.MP3, sha);
        when(storage.exists(key)).thenReturn(true);
        when(storage.open(key))
                .thenAnswer(
                        call -> {
                            assertThat(
                                            TransactionSynchronizationManager
                                                    .isActualTransactionActive())
                                    .isFalse();
                            return new ByteArrayInputStream(bytes);
                        });
        var service =
                new D1AudioAttestationServiceImpl(
                        drafts,
                        evidence,
                        editorial,
                        ledger,
                        new MediaObjectIntegrityServiceImpl(provider),
                        manager);
        var approved =
                new Command(
                        UUID.randomUUID(),
                        2,
                        new Ref(reading, 1),
                        readingDigest,
                        association,
                        rowVersion,
                        sha,
                        null,
                        Decision.APPROVED,
                        "synthetic-pronunciation-only");
        assertThatThrownBy(() -> service.decide(owner, draft, approved))
                .isInstanceOf(LearningValidationException.class)
                .hasMessageContaining("authors");
        String preflight;
        try (var stream = getClass().getResourceAsStream("/learning/d1-mvp-preflight.sql")) {
            preflight = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        String query = preflight.replace(":'draft_id'", "?");
        var before =
                mapper.readTree(jdbc.queryForObject(query, String.class, draft.toString()));
        assertThat(before.path("catalogWords").asInt()).isEqualTo(2);
        assertThat(before.path("wordsMissingLexicalReading").asInt()).isEqualTo(1);
        assertThat(before.path("eligibleAudioCandidates").asInt()).isEqualTo(1);
        assertThat(before.path("currentAttestations").asInt()).isZero();
        assertThat(before.path("audioQueue").get(0).path("assetId").asText())
                .isEqualTo(asset.toString());
        assertThat(before.path("publicationEligible").asBoolean()).isFalse();
        var receipt = service.decide(reviewer, draft, approved);
        var after =
                mapper.readTree(jdbc.queryForObject(query, String.class, draft.toString()));
        assertThat(after.path("currentAttestations").asInt()).isEqualTo(1);
        assertThat(after.path("wordsMissingCurrentAttestation").asInt()).isEqualTo(1);
        assertThat(after.path("linguisticSignoff").asBoolean()).isFalse();
        assertThat(service.decide(reviewer, draft, approved)).isEqualTo(receipt);
        assertThat(current(jdbc, draft)).isEqualTo(1);
        tx.executeWithoutResult(status -> assertThat(drafts.advance(draft, 2)).isTrue());
        assertThat(current(jdbc, draft)).isEqualTo(1);
        var context =
                tx.execute(status -> editorial.contextJson(drafts.find(draft, true).orElseThrow()));
        assertThat(mapper.readTree(context).path("attestations").size()).isEqualTo(1);
        var rejected =
                new Command(
                        UUID.randomUUID(),
                        3,
                        new Ref(reading, 1),
                        readingDigest,
                        association,
                        rowVersion,
                        sha,
                        receipt.id(),
                        Decision.REJECTED,
                        "synthetic-reject");
        var rejection = service.decide(reviewer, draft, rejected);
        assertThat(current(jdbc, draft)).isZero();
        var reapproved =
                new Command(
                        UUID.randomUUID(),
                        3,
                        new Ref(reading, 1),
                        readingDigest,
                        association,
                        rowVersion,
                        sha,
                        rejection.id(),
                        Decision.APPROVED,
                        "synthetic-recheck");
        service.decide(reviewer, draft, reapproved);
        assertThat(current(jdbc, draft)).isEqualTo(1);
        tx.executeWithoutResult(
                status ->
                        jdbc.update(
                                """
UPDATE media_assets SET rights_status='RESTRICTED',rights_by=?,rights_at=now(),
 rights_reason='synthetic restriction' WHERE id=?
""",
                                owner.userId(),
                                asset));
        assertThat(current(jdbc, draft)).isZero();
        var revoked =
                mapper.readTree(jdbc.queryForObject(query, String.class, draft.toString()));
        assertThat(revoked.path("eligibleAudioCandidates").asInt()).isZero();
        assertThat(revoked.path("wordsMissingCurrentAttestation").asInt()).isEqualTo(2);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM learning_d1_audio_attestations WHERE"
                                        + " draft_id=?",
                                Long.class,
                                draft))
                .isEqualTo(3);
    }

    private static long current(JdbcTemplate jdbc, UUID draft) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM learning_d1_current_audio_attestations WHERE draft_id=?",
                Long.class,
                draft);
    }

    private static Actor reviewer(JdbcTemplate jdbc) {
        UUID actor = UUID.randomUUID(), session = UUID.randomUUID(), token = UUID.randomUUID();
        jdbc.update(
                """
INSERT INTO identity_users(id,email,username,full_name,password_hash,role,status,email_verified_at)
VALUES (?,'d1-audio-review@example.test','d1_audio_review','Synthetic audio reviewer',
 'synthetic-hash','ADMIN','ACTIVE',now())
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
                "INSERT INTO learning_candidate_duties(actor_id,duty) VALUES (?,'EDITORIAL')",
                actor);
        return new Actor(actor, session, token);
    }

    private static void seedAudio(
            JdbcTemplate jdbc,
            UUID actor,
            UUID word,
            UUID object,
            UUID asset,
            UUID association,
            String sha,
            int size) {
        jdbc.update(
                "INSERT INTO media_objects(id,format,sha256,size_bytes) VALUES (?,'MP3',?,?)",
                object,
                sha,
                size);
        jdbc.update(
                """
INSERT INTO media_assets(id,object_id,media_type,source_type,provider,source_reference,license_reference,created_by)
VALUES (?,?,'AUDIO','MANUAL','synthetic','fixture:audio','fixture:license',?)
""",
                asset,
                object,
                actor);
        jdbc.update(
                """
UPDATE media_assets SET review_status='APPROVED',reviewed_by=?,reviewed_at=now(),review_reason='synthetic',
 rights_status='CLEARED',rights_by=?,rights_at=now(),rights_reason='synthetic' WHERE id=?
""",
                actor,
                actor,
                asset);
        jdbc.update(
                """
INSERT INTO word_revision_media(id,word_id,revision_no,asset_id,media_type,reading,locale,is_default)
VALUES (?,?,1,?,'AUDIO','nǐ','zh-CN',true)
""",
                association,
                word,
                asset);
    }
}
