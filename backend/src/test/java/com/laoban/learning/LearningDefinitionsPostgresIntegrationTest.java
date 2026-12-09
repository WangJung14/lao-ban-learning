package com.laoban.learning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.learning.application.model.AudioLinkageDtos.LinkTargetAudioCommand;
import com.laoban.learning.application.model.CardPolicyDtos.CreateCardDefinitionCommand;
import com.laoban.learning.application.model.CardPolicyDtos.CreateCardSemanticVersionCommand;
import com.laoban.learning.application.model.CardPolicyDtos.CreateReviewPolicyCommand;
import com.laoban.learning.application.model.CardPolicyDtos.RecordEditorialCompatibilityCommand;
import com.laoban.learning.application.model.CharacterOccurrenceDtos.OccurrenceInput;
import com.laoban.learning.application.model.CharacterOccurrenceDtos.RecordWordOccurrencesCommand;
import com.laoban.learning.application.model.LearningTargetDtos.AddTargetRevisionCommand;
import com.laoban.learning.application.model.LearningTargetDtos.CreateTargetCommand;
import com.laoban.learning.application.model.QuizRubricDtos.AddRubricRevisionCommand;
import com.laoban.learning.application.model.QuizRubricDtos.CreateQuizTemplateCommand;
import com.laoban.learning.application.model.QuizRubricDtos.CreateRubricCommand;
import com.laoban.learning.application.service.AudioLinkageServiceImpl;
import com.laoban.learning.application.service.CardDefinitionPolicyServiceImpl;
import com.laoban.learning.application.service.CharacterOccurrenceServiceImpl;
import com.laoban.learning.application.service.LearningTargetServiceImpl;
import com.laoban.learning.application.service.QuizRubricServiceImpl;
import com.laoban.learning.domain.AudioLinkageDomainRules.AudioEligibilityStatus;
import com.laoban.learning.domain.AudioLinkageDomainRules.ReadingRole;
import com.laoban.learning.domain.CardPolicyDomainRules;
import com.laoban.learning.domain.CardPolicyDomainRules.CompatibilityOutcome;
import com.laoban.learning.domain.CharacterStrokeDomainRules.StrokeEligibilityStatus;
import com.laoban.learning.domain.LearningValidationException;
import com.laoban.learning.domain.QuizRubricDomainRules.QuestionKind;
import com.laoban.learning.infrastructure.persistence.JdbcAudioLinkageRepository;
import com.laoban.learning.infrastructure.persistence.JdbcCardDefinitionPolicyRepository;
import com.laoban.learning.infrastructure.persistence.JdbcCharacterOccurrenceRepository;
import com.laoban.learning.infrastructure.persistence.JdbcLearningTargetRepository;
import com.laoban.learning.infrastructure.persistence.JdbcQuizRubricRepository;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * DEC-WF-05 Sprint 1 PostgreSQL 17 integration tests covering fresh/upgrade migrations and all 15
 * Acceptance Criteria across 09E.02, 09K.02, 09M.02, 09F.01, and 09H.01 using synthetic fixtures.
 */
class LearningDefinitionsPostgresIntegrationTest {
    private static final UUID ADMIN_ID = UUID.fromString("30000000-0000-4000-8000-000000000001");
    private static final UUID WORD_BABA_ID =
            UUID.fromString("30000000-0000-4000-8000-000000000010");
    private static final UUID WORD_SUPP_ID =
            UUID.fromString("30000000-0000-4000-8000-000000000011");
    private static final UUID CHAR_BA_ID = UUID.fromString("30000000-0000-4000-8000-000000000020");
    private static final UUID CHAR_SUPP_ID =
            UUID.fromString("30000000-0000-4000-8000-000000000021");
    private static final UUID AUDIO_OBJ_ID =
            UUID.fromString("30000000-0000-4000-8000-000000000030");
    private static final UUID AUDIO_ASSET_CLEARED =
            UUID.fromString("30000000-0000-4000-8000-000000000031");
    private static final UUID AUDIO_ASSET_RESTRICTED_SAME_HASH =
            UUID.fromString("30000000-0000-4000-8000-000000000032");
    private static final UUID STROKE_OBJ_ID =
            UUID.fromString("30000000-0000-4000-8000-000000000040");
    private static final UUID STROKE_ASSET_CLEARED =
            UUID.fromString("30000000-0000-4000-8000-000000000041");
    private static final UUID STROKE_ASSET_PENDING =
            UUID.fromString("30000000-0000-4000-8000-000000000042");

    @Test
    void upgradeV30ToV31AndVerifyAll15Sprint1AcceptanceCriteriaOnPostgres17() {
        try (var postgres = new PostgreSQLContainer<>("postgres:17-alpine")) {
            postgres.start();
            var dataSource =
                    new DriverManagerDataSource(
                            postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
            var jdbc = new JdbcTemplate(dataSource);

            // 1) Migrate to V30 first, seed synthetic catalog/media fixtures, then upgrade to V31.
            Flyway.configure()
                    .dataSource(dataSource)
                    .locations("classpath:db/migration")
                    .target("30")
                    .load()
                    .migrate();
            seedSyntheticCatalogAndMedia(jdbc);
            var upgrade =
                    Flyway.configure()
                            .dataSource(dataSource)
                            .locations("classpath:db/migration")
                            .load();
            assertThat(upgrade.migrate().migrationsExecuted).isEqualTo(1);
            upgrade.validate();

            var targetService = new LearningTargetServiceImpl(new JdbcLearningTargetRepository(jdbc));
            var rubricService =
                    new QuizRubricServiceImpl(
                            new JdbcQuizRubricRepository(jdbc, new ObjectMapper()));
            var cardService =
                    new CardDefinitionPolicyServiceImpl(
                            new JdbcCardDefinitionPolicyRepository(jdbc));
            var occurrenceService =
                    new CharacterOccurrenceServiceImpl(new JdbcCharacterOccurrenceRepository(jdbc));
            var audioService = new AudioLinkageServiceImpl(new JdbcAudioLinkageRepository(jdbc));

            // -----------------------------------------------------------------
            // 09E.02-AC01..03: Target persistence, immutability, exact catalog ref
            // -----------------------------------------------------------------
            var targetRev1 =
                    targetService.createTarget(
                            new CreateTargetCommand(
                                    WORD_BABA_ID,
                                    1,
                                    "primary-sense",
                                    true,
                                    "bố, ba",
                                    "bà ba",
                                    "Synthetic family noun",
                                    "synthetic://fixture/09E.02/baba#v1",
                                    ADMIN_ID));
            assertThat(targetRev1.revisionNo()).isEqualTo(1);
            assertThat(targetRev1.catalogHanzi()).isEqualTo("爸爸");
            assertThat(targetRev1.canonicalReading()).isEqualTo("ba:4 ba:0");

            // AC01: Duplicate primary target rejected.
            assertThatThrownBy(
                            () ->
                                    targetService.createTarget(
                                            new CreateTargetCommand(
                                                    WORD_BABA_ID,
                                                    1,
                                                    "primary-sense-2",
                                                    true,
                                                    "bố",
                                                    "bà ba",
                                                    "",
                                                    "synthetic://fixture/09E.02/dup",
                                                    ADMIN_ID)))
                    .isInstanceOf(LearningValidationException.class)
                    .hasMessageContaining("primary target");

            // AC01: Wrong word revision and malformed provenance rejected.
            assertThatThrownBy(
                            () ->
                                    targetService.createTarget(
                                            new CreateTargetCommand(
                                                    WORD_SUPP_ID,
                                                    99,
                                                    "bad-rev",
                                                    true,
                                                    "test",
                                                    "bà",
                                                    "",
                                                    "synthetic://fixture/ok",
                                                    ADMIN_ID)))
                    .isInstanceOf(LearningValidationException.class);
            assertThatThrownBy(
                            () ->
                                    targetService.createTarget(
                                            new CreateTargetCommand(
                                                    WORD_SUPP_ID,
                                                    1,
                                                    "bad-prov",
                                                    true,
                                                    "test",
                                                    "bà",
                                                    "",
                                                    "bad provenance with spaces!",
                                                    ADMIN_ID)))
                    .isInstanceOf(LearningValidationException.class);

            // AC02: Append-only trigger rejects UPDATE and DELETE on learning_target_revisions.
            assertThatThrownBy(
                            () ->
                                    jdbc.update(
                                            "UPDATE learning_target_revisions SET sense_gloss_vi='mutated' WHERE target_id=?",
                                            targetRev1.targetId()))
                    .isInstanceOf(DataAccessException.class)
                    .hasMessageContaining("append-only");
            assertThatThrownBy(
                            () ->
                                    jdbc.update(
                                            "DELETE FROM learning_target_revisions WHERE target_id=?",
                                            targetRev1.targetId()))
                    .isInstanceOf(DataAccessException.class)
                    .hasMessageContaining("append-only");

            // Editorial revision rev 2 preserves targetId & wordId; wrong wordId rejected.
            var targetRev2 =
                    targetService.addRevision(
                            new AddTargetRevisionCommand(
                                    targetRev1.targetId(),
                                    WORD_BABA_ID,
                                    1,
                                    "bố (cha)",
                                    "bà ba",
                                    "Editorial refinement",
                                    "synthetic://fixture/09E.02/baba#v2",
                                    ADMIN_ID));
            assertThat(targetRev2.revisionNo()).isEqualTo(2);
            assertThat(targetRev2.semanticDigest()).isNotEqualTo(targetRev1.semanticDigest());
            assertThatThrownBy(
                            () ->
                                    targetService.addRevision(
                                            new AddTargetRevisionCommand(
                                                    targetRev1.targetId(),
                                                    WORD_SUPP_ID,
                                                    1,
                                                    "wrong word",
                                                    "bà",
                                                    "",
                                                    "synthetic://fixture/wrong",
                                                    ADMIN_ID)))
                    .isInstanceOf(LearningValidationException.class);

            // -----------------------------------------------------------------
            // 09K.02-AC01..03: Four core kinds, collision/payload checks, new rev digest
            // -----------------------------------------------------------------
            var rMeaning =
                    rubricService.createRubric(
                            new CreateRubricCommand(
                                    targetRev1.targetId(),
                                    1,
                                    QuestionKind.HANZI_TO_MEANING,
                                    List.of("bố, ba"),
                                    List.of("bố, ba", "mẹ", "anh trai", "em gái"),
                                    null,
                                    ADMIN_ID));
            var rHanzi =
                    rubricService.createRubric(
                            new CreateRubricCommand(
                                    targetRev1.targetId(),
                                    1,
                                    QuestionKind.MEANING_TO_HANZI,
                                    List.of("爸爸"),
                                    List.of("爸爸", "妈妈", "哥哥", "妹妹"),
                                    null,
                                    ADMIN_ID));
            var rPinyin =
                    rubricService.createRubric(
                            new CreateRubricCommand(
                                    targetRev1.targetId(),
                                    1,
                                    QuestionKind.HANZI_TO_PINYIN,
                                    List.of("bà ba"),
                                    List.of("bà ba", "mā ma", "gē ge", "mèi mei"),
                                    null,
                                    ADMIN_ID));
            var rAudio =
                    rubricService.createRubric(
                            new CreateRubricCommand(
                                    targetRev1.targetId(),
                                    1,
                                    QuestionKind.AUDIO_TO_HANZI,
                                    List.of("爸爸"),
                                    List.of("爸爸", "妈妈", "哥哥", "妹妹"),
                                    AUDIO_ASSET_CLEARED,
                                    ADMIN_ID));

            // AC01: Ineligible/restricted audio asset rejected for AUDIO_TO_HANZI.
            assertThatThrownBy(
                            () ->
                                    rubricService.createRubric(
                                            new CreateRubricCommand(
                                                    targetRev1.targetId(),
                                                    1,
                                                    QuestionKind.AUDIO_TO_HANZI,
                                                    List.of("爸爸"),
                                                    List.of("爸爸", "妈妈"),
                                                    AUDIO_ASSET_RESTRICTED_SAME_HASH,
                                                    ADMIN_ID)))
                    .isInstanceOf(LearningValidationException.class);

            // AC02: Templates validate exact kind & rubric FK for all 4 core kinds.
            for (var rubric : List.of(rMeaning, rHanzi, rPinyin, rAudio)) {
                var tpl =
                        rubricService.createTemplateRevision(
                                new CreateQuizTemplateCommand(
                                        null,
                                        rubric.questionKind(),
                                        "m1-gen-v1",
                                        rubric.rubricId(),
                                        rubric.revisionNo(),
                                        "{\"mode\":\"single_select\"}",
                                        "{\"bundle\":\"closed_reviewed\"}",
                                        ADMIN_ID));
                assertThat(tpl.revisionNo()).isEqualTo(1);
                assertThat(tpl.questionKind()).isEqualTo(rubric.questionKind());
            }

            // AC03: Changed semantics produce new revision & distinct digest.
            var rMeaningRev2 =
                    rubricService.addRubricRevision(
                            new AddRubricRevisionCommand(
                                    rMeaning.rubricId(),
                                    targetRev2.targetId(),
                                    2,
                                    QuestionKind.HANZI_TO_MEANING,
                                    List.of("bố (cha)"),
                                    List.of("bố (cha)", "mẹ", "anh trai", "em gái"),
                                    null,
                                    ADMIN_ID));
            assertThat(rMeaningRev2.revisionNo()).isEqualTo(2);
            assertThat(rMeaningRev2.semanticDigest()).isNotEqualTo(rMeaning.semanticDigest());

            // -----------------------------------------------------------------
            // 09M.02-AC01..03: Primary card, editorial reuse, incompatible new version
            // -----------------------------------------------------------------
            var policy =
                    cardService.createReviewPolicy(
                            new CreateReviewPolicyCommand(
                                    null,
                                    CardPolicyDomainRules.APPROVED_ALGORITHM,
                                    CardPolicyDomainRules.APPROVED_LIBRARY_PIN,
                                    new BigDecimal("0.90"),
                                    "policy-v1",
                                    "{\"learningStepsMinutes\":[1,10],\"fuzz\":false}",
                                    ADMIN_ID));
            var cardV1 =
                    cardService.createPrimaryCard(
                            new CreateCardDefinitionCommand(
                                    targetRev1.targetId(),
                                    1,
                                    CardPolicyDomainRules.PRIMARY_DIRECTION_CODE,
                                    rMeaning.rubricId(),
                                    1,
                                    policy.policyId(),
                                    policy.revisionNo(),
                                    ADMIN_ID));
            assertThat(cardV1.semanticVersion()).isEqualTo(1);

            // AC01: Duplicate primary card for same target rejected.
            assertThatThrownBy(
                            () ->
                                    cardService.createPrimaryCard(
                                            new CreateCardDefinitionCommand(
                                                    targetRev1.targetId(),
                                                    1,
                                                    CardPolicyDomainRules.PRIMARY_DIRECTION_CODE,
                                                    rMeaning.rubricId(),
                                                    1,
                                                    policy.policyId(),
                                                    policy.revisionNo(),
                                                    ADMIN_ID)))
                    .isInstanceOf(LearningValidationException.class)
                    .hasMessageContaining("already exists");

            // AC02: Editorial compatibility decision preserves cardId + semanticVersion=1.
            var compat =
                    cardService.recordEditorialCompatibility(
                            new RecordEditorialCompatibilityCommand(
                                    cardV1.cardId(),
                                    1,
                                    targetRev1.targetId(),
                                    1,
                                    2,
                                    "review://09M.02/editorial-equiv-1",
                                    ADMIN_ID));
            assertThat(compat.outcome()).isEqualTo(CompatibilityOutcome.COMPATIBLE_EDITORIAL_REUSE);
            assertThat(compat.oldSemanticVersion()).isEqualTo(1);
            assertThat(compat.newSemanticVersion()).isEqualTo(1);

            // AC03: Incompatible semantic change creates semanticVersion=2; v1 stays immutable.
            var cardV2 =
                    cardService.createIncompatibleSemanticVersion(
                            new CreateCardSemanticVersionCommand(
                                    cardV1.cardId(),
                                    targetRev2.targetId(),
                                    2,
                                    rMeaningRev2.rubricId(),
                                    2,
                                    policy.policyId(),
                                    policy.revisionNo(),
                                    1,
                                    "review://09M.02/semantic-change-2",
                                    ADMIN_ID));
            assertThat(cardV2.semanticVersion()).isEqualTo(2);
            assertThat(cardService.findCardVersion(cardV1.cardId(), 1)).isPresent();

            // -----------------------------------------------------------------
            // 09F.01-AC01..03: Repeated Han + supplementary Unicode + stroke blocking
            // -----------------------------------------------------------------
            var babaOcc =
                    occurrenceService.recordWordOccurrences(
                            new RecordWordOccurrencesCommand(
                                    WORD_BABA_ID,
                                    1,
                                    List.of(
                                            new OccurrenceInput(
                                                    0,
                                                    CHAR_BA_ID,
                                                    1,
                                                    STROKE_ASSET_CLEARED,
                                                    true,
                                                    8),
                                            new OccurrenceInput(
                                                    1,
                                                    CHAR_BA_ID,
                                                    1,
                                                    STROKE_ASSET_PENDING,
                                                    true,
                                                    8)),
                                    ADMIN_ID));
            assertThat(babaOcc).hasSize(2);
            assertThat(babaOcc.get(0).codepointPosition()).isEqualTo(0);
            assertThat(babaOcc.get(0).eligibilityStatus())
                    .isEqualTo(StrokeEligibilityStatus.ELIGIBLE);
            assertThat(babaOcc.get(1).codepointPosition()).isEqualTo(1);
            assertThat(babaOcc.get(1).eligibilityStatus())
                    .isEqualTo(StrokeEligibilityStatus.BLOCKED_RIGHTS_PENDING);

            // Supplementary Unicode word '爸𠀀' preserves codepoint positions 0 and 1.
            var suppOcc =
                    occurrenceService.recordWordOccurrences(
                            new RecordWordOccurrencesCommand(
                                    WORD_SUPP_ID,
                                    1,
                                    List.of(
                                            new OccurrenceInput(
                                                    0,
                                                    CHAR_BA_ID,
                                                    1,
                                                    STROKE_ASSET_CLEARED,
                                                    true,
                                                    8),
                                            new OccurrenceInput(
                                                    1, CHAR_SUPP_ID, 1, null, false, null)),
                                    ADMIN_ID));
            assertThat(suppOcc).hasSize(2);
            assertThat(suppOcc.get(1).characterHanzi()).isEqualTo("\uD840\uDC00");
            assertThat(suppOcc.get(1).eligibilityStatus())
                    .isEqualTo(StrokeEligibilityStatus.BLOCKED_MISSING_STROKE);

            // -----------------------------------------------------------------
            // 09H.01-AC01..03: Exact reading linkage, same-hash independent rights, unavailable
            // -----------------------------------------------------------------
            var audioEligible =
                    audioService.linkTargetAudio(
                            new LinkTargetAudioCommand(
                                    targetRev1.targetId(),
                                    1,
                                    ReadingRole.LEXICAL,
                                    "bà ba",
                                    AUDIO_ASSET_CLEARED,
                                    true,
                                    ADMIN_ID));
            assertThat(audioEligible.eligibilityStatus())
                    .isEqualTo(AudioEligibilityStatus.ELIGIBLE);

            // AC02: Distinct asset with IDENTICAL SHA-256 but RESTRICTED rights is UNAVAILABLE_REVOKED.
            var audioRevokedSameHash =
                    audioService.linkTargetAudio(
                            new LinkTargetAudioCommand(
                                    targetRev1.targetId(),
                                    1,
                                    ReadingRole.CONTEXTUAL_SURFACE,
                                    "bà ba",
                                    AUDIO_ASSET_RESTRICTED_SAME_HASH,
                                    true,
                                    ADMIN_ID));
            assertThat(audioRevokedSameHash.assetObjectSha256())
                    .isEqualTo(audioEligible.assetObjectSha256());
            assertThat(audioRevokedSameHash.eligibilityStatus())
                    .isEqualTo(AudioEligibilityStatus.UNAVAILABLE_REVOKED);

            // AC03: Missing audio explicitly UNAVAILABLE_MISSING (no TTS fallback).
            var audioMissing =
                    audioService.linkTargetAudio(
                            new LinkTargetAudioCommand(
                                    targetRev2.targetId(),
                                    2,
                                    ReadingRole.LEXICAL,
                                    "bà ba",
                                    null,
                                    true,
                                    ADMIN_ID));
            assertThat(audioMissing.eligibilityStatus())
                    .isEqualTo(AudioEligibilityStatus.UNAVAILABLE_MISSING);
            assertThat(audioMissing.audioAssetId()).isNull();
        }
    }

    private static void seedSyntheticCatalogAndMedia(JdbcTemplate jdbc) {
        var now = Timestamp.from(Instant.now());
        jdbc.update(
                """
                INSERT INTO identity_users(id, email, password_hash, role, status, email_verified_at)
                VALUES (?, 's1-admin@example.test', 'synthetic-hash', 'ADMIN', 'ACTIVE', ?)
                """,
                ADMIN_ID,
                now);
        jdbc.update("INSERT INTO words(id) VALUES (?), (?)", WORD_BABA_ID, WORD_SUPP_ID);
        jdbc.update(
                """
                INSERT INTO word_revisions(
                    word_id, revision_no, hanzi, pinyin, meaning_vi, meaning_en,
                    search_hanzi, search_pinyin, search_meaning, created_by
                )
                VALUES
                    (?, 1, '爸爸', 'bà ba', 'bố, ba', 'father', '爸爸', 'baba', 'bo ba', ?),
                    (?, 1, ?, 'bà yī', 'synthetic supp', 'synthetic', ?, 'bayi', 'synthetic', ?)
                """,
                WORD_BABA_ID,
                ADMIN_ID,
                WORD_SUPP_ID,
                "爸\uD840\uDC00",
                "爸\uD840\uDC00",
                ADMIN_ID);
        jdbc.update(
                "INSERT INTO characters(id, hanzi) VALUES (?, '爸'), (?, ?)",
                CHAR_BA_ID,
                CHAR_SUPP_ID,
                "\uD840\uDC00");
        jdbc.update(
                """
                INSERT INTO character_revisions(
                    character_id, revision_no, readings, stroke_count, meaning_vi, created_by
                )
                VALUES
                    (?, 1, '[{"pinyin":"bà","meaningVi":"bố"}]'::jsonb, 8, 'bố', ?),
                    (?, 1, '[{"pinyin":"yī","meaningVi":"supp"}]'::jsonb, 1, 'supp', ?)
                """,
                CHAR_BA_ID,
                ADMIN_ID,
                CHAR_SUPP_ID,
                ADMIN_ID);

        String audioHash = "a".repeat(64);
        String strokeHash = "b".repeat(64);
        jdbc.update(
                """
                INSERT INTO media_objects(id, format, sha256, size_bytes)
                VALUES (?, 'MP3', ?, 1024), (?, 'HANZI_WRITER_JSON', ?, 512)
                """,
                AUDIO_OBJ_ID,
                audioHash,
                STROKE_OBJ_ID,
                strokeHash);
        jdbc.update(
                """
                INSERT INTO media_assets(
                    id, object_id, media_type, source_type, provider,
                    source_reference, license_reference, status,
                    review_status, rights_status,
                    created_by, created_at
                )
                VALUES
                    (?, ?, 'AUDIO', 'NATIVE', 'synthetic', 'synth://a1', 'CC0-synthetic', 'READY',
                     'PENDING_REVIEW', 'PENDING', ?, ?),
                    (?, ?, 'AUDIO', 'NATIVE', 'synthetic', 'synth://a2', 'restricted-synthetic', 'READY',
                     'PENDING_REVIEW', 'PENDING', ?, ?),
                    (?, ?, 'STROKE_DATA', 'MANUAL', 'synthetic', 'synth://s1', 'CC0-synthetic', 'READY',
                     'PENDING_REVIEW', 'PENDING', ?, ?),
                    (?, ?, 'STROKE_DATA', 'MANUAL', 'synthetic', 'synth://s2', 'pending-synthetic', 'READY',
                     'PENDING_REVIEW', 'PENDING', ?, ?)
                """,
                AUDIO_ASSET_CLEARED,
                AUDIO_OBJ_ID,
                ADMIN_ID,
                now,
                AUDIO_ASSET_RESTRICTED_SAME_HASH,
                AUDIO_OBJ_ID,
                ADMIN_ID,
                now,
                STROKE_ASSET_CLEARED,
                STROKE_OBJ_ID,
                ADMIN_ID,
                now,
                STROKE_ASSET_PENDING,
                STROKE_OBJ_ID,
                ADMIN_ID,
                now);
        jdbc.update(
                """
                UPDATE media_assets
                SET review_status = 'APPROVED',
                    reviewed_by = ?,
                    reviewed_at = ?,
                    review_reason = 'synthetic ok',
                    rights_status = 'CLEARED',
                    rights_by = ?,
                    rights_at = ?,
                    rights_reason = 'synthetic cleared'
                WHERE id IN (?, ?)
                """,
                ADMIN_ID,
                now,
                ADMIN_ID,
                now,
                AUDIO_ASSET_CLEARED,
                STROKE_ASSET_CLEARED);
        jdbc.update(
                """
                UPDATE media_assets
                SET review_status = 'APPROVED',
                    reviewed_by = ?,
                    reviewed_at = ?,
                    review_reason = 'synthetic ok',
                    rights_status = 'RESTRICTED',
                    rights_by = ?,
                    rights_at = ?,
                    rights_reason = 'synthetic revoked'
                WHERE id = ?
                """,
                ADMIN_ID,
                now,
                ADMIN_ID,
                now,
                AUDIO_ASSET_RESTRICTED_SAME_HASH);
        jdbc.update(
                """
                UPDATE media_assets
                SET review_status = 'APPROVED',
                    reviewed_by = ?,
                    reviewed_at = ?,
                    review_reason = 'synthetic ok'
                WHERE id = ?
                """,
                ADMIN_ID,
                now,
                STROKE_ASSET_PENDING);
    }
}
