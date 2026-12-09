package com.laoban.learning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.learning.application.model.AudioLinkageDtos.AudioLinkView;
import com.laoban.learning.application.model.AudioLinkageDtos.LinkTargetAudioCommand;
import com.laoban.learning.application.model.CardPolicyDtos.CardVersionView;
import com.laoban.learning.application.model.CardPolicyDtos.CompatibilityDecisionView;
import com.laoban.learning.application.model.CardPolicyDtos.CreateCardDefinitionCommand;
import com.laoban.learning.application.model.CardPolicyDtos.CreateCardSemanticVersionCommand;
import com.laoban.learning.application.model.CardPolicyDtos.CreateReviewPolicyCommand;
import com.laoban.learning.application.model.CardPolicyDtos.RecordEditorialCompatibilityCommand;
import com.laoban.learning.application.model.CardPolicyDtos.ReviewPolicyView;
import com.laoban.learning.application.model.CharacterOccurrenceDtos.CharacterOccurrenceView;
import com.laoban.learning.application.model.CharacterOccurrenceDtos.OccurrenceInput;
import com.laoban.learning.application.model.CharacterOccurrenceDtos.RecordWordOccurrencesCommand;
import com.laoban.learning.application.model.LearningTargetDtos.AddTargetRevisionCommand;
import com.laoban.learning.application.model.LearningTargetDtos.CreateTargetCommand;
import com.laoban.learning.application.model.LearningTargetDtos.TargetRevisionView;
import com.laoban.learning.application.model.QuizRubricDtos.AddRubricRevisionCommand;
import com.laoban.learning.application.model.QuizRubricDtos.CreateQuizTemplateCommand;
import com.laoban.learning.application.model.QuizRubricDtos.CreateRubricCommand;
import com.laoban.learning.application.model.QuizRubricDtos.QuizTemplateView;
import com.laoban.learning.application.model.QuizRubricDtos.RubricRevisionView;
import com.laoban.learning.application.port.in.AudioLinkageService;
import com.laoban.learning.application.port.in.CardDefinitionPolicyService;
import com.laoban.learning.application.port.in.CharacterOccurrenceService;
import com.laoban.learning.application.port.in.LearningTargetService;
import com.laoban.learning.application.port.in.QuizRubricService;
import com.laoban.learning.application.service.AudioLinkageServiceImpl;
import com.laoban.learning.application.service.CardDefinitionPolicyServiceImpl;
import com.laoban.learning.application.service.CharacterOccurrenceServiceImpl;
import com.laoban.learning.application.service.LearningTargetServiceImpl;
import com.laoban.learning.application.service.QuizRubricServiceImpl;
import com.laoban.learning.domain.AudioLinkageDomainRules.AudioEligibilityStatus;
import com.laoban.learning.domain.AudioLinkageDomainRules.ReadingRole;
import com.laoban.learning.domain.CardPolicyDomainRules.CompatibilityOutcome;
import com.laoban.learning.domain.CardPolicyDomainRules.Fsrs6PolicyDocument;
import com.laoban.learning.domain.CharacterStrokeDomainRules.StrokeEligibilityStatus;
import com.laoban.learning.domain.LearningValidationException;
import com.laoban.learning.domain.PinyinNormalizer.NotationMode;
import com.laoban.learning.domain.QuizRubricDomainRules;
import com.laoban.learning.domain.QuizRubricDomainRules.DistractorPolicy;
import com.laoban.learning.domain.QuizRubricDomainRules.QuestionKind;
import com.laoban.learning.domain.QuizRubricDomainRules.StimulusContract;
import com.laoban.learning.domain.QuizRubricDomainRules.StimulusPromptKind;
import com.laoban.learning.infrastructure.media.LocalMediaContentVerifier;
import com.laoban.learning.infrastructure.persistence.JdbcAudioLinkageRepository;
import com.laoban.learning.infrastructure.persistence.JdbcCardDefinitionPolicyRepository;
import com.laoban.learning.infrastructure.persistence.JdbcCharacterOccurrenceRepository;
import com.laoban.learning.infrastructure.persistence.JdbcLearningTargetRepository;
import com.laoban.learning.infrastructure.persistence.JdbcQuizRubricRepository;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * Isolated PostgreSQL 17 integration & hardening test for Sprint 1 (V30 -> V31 -> V32).
 * Verifies all 15 Sprint 1 ACs plus S1-TL-01, S1-TL-02, S1-TL-03, authoritative bytes/stroke
 * verification, snapshot vs live eligibility separation, and direct SQL FK/trigger negatives.
 */
@Testcontainers
class LearningDefinitionsPostgresIntegrationTest {
    @Container
    static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>("postgres:17-alpine");

    private static final UUID ADMIN_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID WORD_A_ID = UUID.fromString("20000000-0000-0000-0000-000000000001");
    private static final UUID WORD_B_ID = UUID.fromString("20000000-0000-0000-0000-000000000002");
    private static final UUID CHAR_BA_ID = UUID.fromString("30000000-0000-0000-0000-000000000001");
    private static final UUID CHAR_MA_ID = UUID.fromString("30000000-0000-0000-0000-000000000002");
    private static final UUID CHAR_SUPP_ID =
            UUID.fromString("30000000-0000-0000-0000-000000000003");
    private static final UUID AUDIO_OBJ_A = UUID.fromString("40000000-0000-0000-0000-000000000001");
    private static final UUID AUDIO_OBJ_B = UUID.fromString("40000000-0000-0000-0000-000000000002");
    private static final UUID STROKE_OBJ_BA =
            UUID.fromString("40000000-0000-0000-0000-000000000003");
    private static final UUID STROKE_OBJ_SUPP =
            UUID.fromString("40000000-0000-0000-0000-000000000004");
    private static final UUID STROKE_OBJ_BAD_COUNT =
            UUID.fromString("40000000-0000-0000-0000-000000000005");
    private static final UUID AUDIO_A_CLEARED =
            UUID.fromString("50000000-0000-0000-0000-000000000001");
    private static final UUID AUDIO_A_REVOCABLE =
            UUID.fromString("50000000-0000-0000-0000-000000000002");
    private static final UUID AUDIO_B_CLEARED =
            UUID.fromString("50000000-0000-0000-0000-000000000003");
    private static final UUID AUDIO_A_SAME_HASH_RESTRICTED =
            UUID.fromString("50000000-0000-0000-0000-000000000004");
    private static final UUID STROKE_BA_CLEARED =
            UUID.fromString("50000000-0000-0000-0000-000000000005");
    private static final UUID STROKE_SUPP_CLEARED =
            UUID.fromString("50000000-0000-0000-0000-000000000006");
    private static final UUID STROKE_MA_BAD_COUNT =
            UUID.fromString("50000000-0000-0000-0000-000000000007");

    private static final List<BigDecimal> FSRS6_REF_21_WEIGHTS =
            List.of(
                    new BigDecimal("0.212"),
                    new BigDecimal("1.2931"),
                    new BigDecimal("2.3065"),
                    new BigDecimal("8.2956"),
                    new BigDecimal("6.4133"),
                    new BigDecimal("0.8334"),
                    new BigDecimal("3.0194"),
                    new BigDecimal("0.001"),
                    new BigDecimal("1.8722"),
                    new BigDecimal("0.1666"),
                    new BigDecimal("0.796"),
                    new BigDecimal("1.4835"),
                    new BigDecimal("0.0614"),
                    new BigDecimal("0.2629"),
                    new BigDecimal("1.6483"),
                    new BigDecimal("0.6014"),
                    new BigDecimal("1.8729"),
                    new BigDecimal("0.5425"),
                    new BigDecimal("0.0912"),
                    new BigDecimal("0.0658"),
                    new BigDecimal("0.1542"));

    @TempDir Path mediaRoot;

    @Test
    void upgradeV30ToV32AndVerifyAll15AcsAndS1Tl01To03HardeningOnPostgres17() throws Exception {
        DriverManagerDataSource ds =
                new DriverManagerDataSource(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword());

        // 1. Migrate to V30 baseline, seed synthetic catalog + media + links, then upgrade to V32.
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").target("30").load().migrate();

        JdbcTemplate jdbc = new JdbcTemplate(ds);
        TransactionTemplate tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        StagedMediaPaths staged = seedSyntheticCatalogAndMedia(jdbc, tx, mediaRoot);

        Flyway upgrade = Flyway.configure().dataSource(ds).locations("classpath:db/migration").load();
        upgrade.migrate();
        upgrade.validate();
        assertThat(upgrade.info().current().getVersion().getVersion()).isEqualTo("32");

        ObjectMapper mapper = new ObjectMapper();
        LocalMediaContentVerifier verifier =
                new LocalMediaContentVerifier(mediaRoot.toString(), mapper);

        LearningTargetService targetService =
                new LearningTargetServiceImpl(new JdbcLearningTargetRepository(jdbc));
        QuizRubricService rubricService =
                new QuizRubricServiceImpl(new JdbcQuizRubricRepository(jdbc, mapper), verifier);
        CardDefinitionPolicyService cardService =
                new CardDefinitionPolicyServiceImpl(new JdbcCardDefinitionPolicyRepository(jdbc));
        CharacterOccurrenceService occurrenceService =
                new CharacterOccurrenceServiceImpl(
                        new JdbcCharacterOccurrenceRepository(jdbc), verifier);
        AudioLinkageService audioService =
                new AudioLinkageServiceImpl(new JdbcAudioLinkageRepository(jdbc), verifier);

        // =========================================================================
        // 09E.02: Targets & Immutable Revisions
        // =========================================================================
        TargetRevisionView targetA1 =
                targetService.createTarget(
                        new CreateTargetCommand(
                                WORD_A_ID,
                                1,
                                "baba-primary",
                                true,
                                "bố",
                                "bà ba",
                                "family term",
                                "review/09E/target-a-1",
                                ADMIN_ID));
        assertThat(targetA1.canonicalReading()).isEqualTo("ba:4 ba:0");

        TargetRevisionView targetASecondary =
                targetService.createTarget(
                        new CreateTargetCommand(
                                WORD_A_ID,
                                1,
                                "baba-secondary",
                                false,
                                "cha",
                                "bà ba",
                                "non-primary sense",
                                "review/09E/target-a-sec",
                                ADMIN_ID));

        TargetRevisionView targetB1 =
                targetService.createTarget(
                        new CreateTargetCommand(
                                WORD_B_ID,
                                1,
                                "mama-primary",
                                true,
                                "mẹ",
                                "mā ma",
                                "family term",
                                "review/09E/target-b-1",
                                ADMIN_ID));

        // Editorial revision 2 (same gloss + reading, updated contextNote)
        TargetRevisionView targetA2Editorial =
                targetService.addRevision(
                        new AddTargetRevisionCommand(
                                targetA1.targetId(),
                                WORD_A_ID,
                                1,
                                "bố",
                                "bà ba",
                                "updated editorial context note",
                                "review/09E/target-a-2-ed",
                                ADMIN_ID));
        // Semantic revision 3 (changed gloss -> requires INCOMPATIBLE_NEW_VERSION)
        TargetRevisionView targetA3Semantic =
                targetService.addRevision(
                        new AddTargetRevisionCommand(
                                targetA1.targetId(),
                                WORD_A_ID,
                                1,
                                "cha ruột",
                                "bà ba",
                                "narrowed semantic gloss",
                                "review/09E/target-a-3-sem",
                                ADMIN_ID));

        // Immutable trigger guard
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "UPDATE learning_target_revisions SET sense_gloss_vi = 'tamper'"
                                                + " WHERE target_id = ? AND revision_no = 1",
                                        targetA1.targetId()))
                .isInstanceOf(DataAccessException.class);

        // =========================================================================
        // 09K.02 + S1-TL-01 + S1-TL-03: Rubrics, Templates & Exact Audio Association
        // =========================================================================
        RubricRevisionView recognitionA1 =
                rubricService.createRubric(
                        new CreateRubricCommand(
                                targetA1.targetId(),
                                1,
                                QuestionKind.HANZI_TO_MEANING,
                                null,
                                null,
                                List.of("bố"),
                                List.of("bố", "mẹ", "anh", "chị"),
                                null,
                                ADMIN_ID));

        RubricRevisionView pinyinA1 =
                rubricService.createRubric(
                        new CreateRubricCommand(
                                targetA1.targetId(),
                                1,
                                QuestionKind.HANZI_TO_PINYIN,
                                NotationMode.MARKED,
                                ReadingRole.LEXICAL,
                                List.of("bà ba"),
                                List.of("bà ba", "mā ma", "gē ge", "dì di"),
                                null,
                                ADMIN_ID));

        // S1-TL-01: AUDIO_TO_HANZI with WRONG word's cleared audio asset must be REJECTED!
        assertThatThrownBy(
                        () ->
                                rubricService.createRubric(
                                        new CreateRubricCommand(
                                                targetA1.targetId(),
                                                1,
                                                QuestionKind.AUDIO_TO_HANZI,
                                                null,
                                                ReadingRole.LEXICAL,
                                                List.of("爸" + "\uD840\uDC00" + "爸"),
                                                List.of("爸" + "\uD840\uDC00" + "爸", "妈妈", "哥哥"),
                                                AUDIO_B_CLEARED,
                                                ADMIN_ID)))
                .isInstanceOf(LearningValidationException.class)
                .hasMessageContaining("word_revision_media");

        // Valid AUDIO_TO_HANZI with exact associated WORD_A cleared & verified audio
        RubricRevisionView audioRubricA1 =
                rubricService.createRubric(
                        new CreateRubricCommand(
                                targetA1.targetId(),
                                1,
                                QuestionKind.AUDIO_TO_HANZI,
                                null,
                                ReadingRole.LEXICAL,
                                List.of("爸" + "\uD840\uDC00" + "爸"),
                                List.of("爸" + "\uD840\uDC00" + "爸", "妈妈", "哥哥"),
                                AUDIO_A_CLEARED,
                                ADMIN_ID));
        assertThat(audioRubricA1.audioAssetId()).isEqualTo(AUDIO_A_CLEARED);

        // S1-TL-01 Direct SQL negative: AUDIO_TO_HANZI pointing to WORD_B audio must fail DB FK!
        UUID rogueRubricId = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO learning_rubrics(id, target_id, question_kind, created_by)"
                        + " VALUES (?, ?, 'AUDIO_TO_HANZI', ?)",
                rogueRubricId,
                targetA1.targetId(),
                ADMIN_ID);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        """
                                        INSERT INTO learning_rubric_revisions(
                                            rubric_id, revision_no, target_id, target_revision_no,
                                            word_id, word_revision_no, question_kind,
                                            normalization_version, accepted_answers, options_bundle,
                                            audio_asset_id, audio_media_type, semantic_digest, created_by
                                        )
                                        VALUES (?, 1, ?, 1, ?, 1, 'AUDIO_TO_HANZI',
                                                'PINYIN_CORE_V1', '["爸爸"]'::jsonb, '["爸爸","妈妈"]'::jsonb,
                                                ?, 'AUDIO', ?, ?)
                                        """,
                                        rogueRubricId,
                                        targetA1.targetId(),
                                        WORD_A_ID,
                                        AUDIO_B_CLEARED,
                                        "a".repeat(64),
                                        ADMIN_ID))
                .isInstanceOf(DataAccessException.class);

        // Typed QuizTemplate contract (S1-TL-03)
        QuizTemplateView templateA1 =
                rubricService.createTemplateRevision(
                        new CreateQuizTemplateCommand(
                                null,
                                QuestionKind.AUDIO_TO_HANZI,
                                "gen-m1-v1",
                                audioRubricA1.rubricId(),
                                1,
                                new StimulusContract(
                                        StimulusPromptKind.AUDIO_CLIP,
                                        "Play vocabulary audio clip",
                                        "",
                                        ReadingRole.LEXICAL,
                                        "review/09K/stim-a1"),
                                new DistractorPolicy(
                                        QuizRubricDomainRules.CLOSED_REVIEWED_BUNDLE_MODE,
                                        2,
                                        4,
                                        true,
                                        "review/09K/dist-a1"),
                                ADMIN_ID));
        assertThat(templateA1.mode()).isEqualTo("M1_PRACTICE");

        // S1-TL-02 Direct SQL negative: template kind mismatch fails DB FK
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        """
                                        INSERT INTO learning_quiz_templates(
                                            template_id, revision_no, mode, question_kind,
                                            generator_version, rubric_id, rubric_revision_no,
                                            stimulus_contract, distractor_policy, semantic_digest, created_by
                                        )
                                        VALUES (?, 1, 'M1_PRACTICE', 'HANZI_TO_MEANING',
                                                'gen-m1-v1', ?, 1, '{}'::jsonb, '{}'::jsonb, ?, ?)
                                        """,
                                        UUID.randomUUID(),
                                        audioRubricA1.rubricId(),
                                        "b".repeat(64),
                                        ADMIN_ID))
                .isInstanceOf(DataAccessException.class);

        // =========================================================================
        // 09M.02 + S1-TL-02 + S1-TL-03: Typed FSRS-6 Policy, Exact Card Pins & Compatibility
        // =========================================================================
        ReviewPolicyView policyV1 =
                cardService.createReviewPolicy(
                        new CreateReviewPolicyCommand(
                                null,
                                "FSRS-6",
                                "ts-fsrs@5.4.2",
                                new BigDecimal("0.90"),
                                "09M.02-v2",
                                new Fsrs6PolicyDocument(
                                        "FSRS-6",
                                        "ts-fsrs@5.4.2-ref-21",
                                        FSRS6_REF_21_WEIGHTS,
                                        false,
                                        true,
                                        List.of(1, 10),
                                        List.of(10),
                                        36500,
                                        "UTC_CALENDAR_DAY"),
                                ADMIN_ID));

        // S1-TL-02: Non-primary target card must be REJECTED (Java + Direct SQL FK)
        RubricRevisionView secRubric =
                rubricService.createRubric(
                        new CreateRubricCommand(
                                targetASecondary.targetId(),
                                1,
                                QuestionKind.HANZI_TO_MEANING,
                                null,
                                null,
                                List.of("cha"),
                                List.of("cha", "mẹ"),
                                null,
                                ADMIN_ID));
        assertThatThrownBy(
                        () ->
                                cardService.createPrimaryCard(
                                        new CreateCardDefinitionCommand(
                                                targetASecondary.targetId(),
                                                1,
                                                "RECOGNIZE_MEANING",
                                                secRubric.rubricId(),
                                                1,
                                                policyV1.policyId(),
                                                1,
                                                ADMIN_ID)))
                .isInstanceOf(LearningValidationException.class)
                .hasMessageContaining("primary");

        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        """
                                        INSERT INTO learning_card_definitions(
                                            id, target_id, target_is_primary, direction_code, created_by
                                        )
                                        VALUES (?, ?, true, 'RECOGNIZE_MEANING', ?)
                                        """,
                                        UUID.randomUUID(),
                                        targetASecondary.targetId(),
                                        ADMIN_ID))
                .isInstanceOf(DataAccessException.class);

        // S1-TL-02: Non-recognition rubric (HANZI_TO_PINYIN) on primary card REJECTED
        assertThatThrownBy(
                        () ->
                                cardService.createPrimaryCard(
                                        new CreateCardDefinitionCommand(
                                                targetA1.targetId(),
                                                1,
                                                "RECOGNIZE_MEANING",
                                                pinyinA1.rubricId(),
                                                1,
                                                policyV1.policyId(),
                                                1,
                                                ADMIN_ID)))
                .isInstanceOf(LearningValidationException.class)
                .hasMessageContaining("HANZI_TO_MEANING");

        // Create valid primary card v1 on targetA1 rev 1
        CardVersionView cardA1 =
                cardService.createPrimaryCard(
                        new CreateCardDefinitionCommand(
                                targetA1.targetId(),
                                1,
                                "RECOGNIZE_MEANING",
                                recognitionA1.rubricId(),
                                1,
                                policyV1.policyId(),
                                1,
                                ADMIN_ID));

        // S1-TL-02 Direct SQL negative: card_version with wrong target_revision_no for rubric fails FK!
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        """
                                        INSERT INTO learning_card_versions(
                                            card_id, semantic_version, target_id, target_revision_no,
                                            rubric_id, rubric_revision_no, rubric_question_kind,
                                            review_policy_id, review_policy_revision_no,
                                            semantic_digest, created_by
                                        )
                                        VALUES (?, 99, ?, 2, ?, 1, 'HANZI_TO_MEANING', ?, 1, ?, ?)
                                        """,
                                        cardA1.cardId(),
                                        targetA1.targetId(),
                                        recognitionA1.rubricId(),
                                        policyV1.policyId(),
                                        "c".repeat(64),
                                        ADMIN_ID))
                .isInstanceOf(DataAccessException.class);

        // S1-TL-02: Editorial reuse with wrong targetId REJECTED
        assertThatThrownBy(
                        () ->
                                cardService.recordEditorialCompatibility(
                                        new RecordEditorialCompatibilityCommand(
                                                cardA1.cardId(),
                                                1,
                                                targetB1.targetId(),
                                                1,
                                                2,
                                                "review/09M/wrong-target",
                                                ADMIN_ID)))
                .isInstanceOf(LearningValidationException.class)
                .hasMessageContaining("target");

        // S1-TL-02: Editorial reuse across changed meaning (rev 1 -> rev 3) REJECTED!
        assertThatThrownBy(
                        () ->
                                cardService.recordEditorialCompatibility(
                                        new RecordEditorialCompatibilityCommand(
                                                cardA1.cardId(),
                                                1,
                                                targetA1.targetId(),
                                                1,
                                                targetA3Semantic.revisionNo(),
                                                "review/09M/false-editorial",
                                                ADMIN_ID)))
                .isInstanceOf(LearningValidationException.class)
                .hasMessageContaining("senseGlossVi");

        // Valid editorial reuse (rev 1 -> rev 2, identical gloss & reading)
        CompatibilityDecisionView editorialReuse =
                cardService.recordEditorialCompatibility(
                        new RecordEditorialCompatibilityCommand(
                                cardA1.cardId(),
                                1,
                                targetA1.targetId(),
                                1,
                                targetA2Editorial.revisionNo(),
                                "review/09M/editorial-1-to-2",
                                ADMIN_ID));
        assertThat(editorialReuse.outcome())
                .isEqualTo(CompatibilityOutcome.COMPATIBLE_EDITORIAL_REUSE);

        // S1-TL-02: Incompatible new semantic version with forged priorTargetRevisionNo=1 (should be 2!) REJECTED
        RubricRevisionView recognitionA3 =
                rubricService.addRubricRevision(
                        new AddRubricRevisionCommand(
                                recognitionA1.rubricId(),
                                targetA1.targetId(),
                                targetA3Semantic.revisionNo(),
                                QuestionKind.HANZI_TO_MEANING,
                                null,
                                null,
                                List.of("cha ruột"),
                                List.of("cha ruột", "mẹ", "anh"),
                                null,
                                ADMIN_ID));

        assertThatThrownBy(
                        () ->
                                cardService.createIncompatibleSemanticVersion(
                                        new CreateCardSemanticVersionCommand(
                                                cardA1.cardId(),
                                                targetA1.targetId(),
                                                1, // forged: effective prior rev is now 2!
                                                targetA3Semantic.revisionNo(),
                                                recognitionA3.rubricId(),
                                                recognitionA3.revisionNo(),
                                                policyV1.policyId(),
                                                1,
                                                "review/09M/forged-prior",
                                                ADMIN_ID)))
                .isInstanceOf(LearningValidationException.class)
                .hasMessageContaining("effective prior");

        // Valid INCOMPATIBLE_NEW_VERSION (effective prior rev 2 -> rev 3, new rubric rev 2)
        CardVersionView cardA2 =
                cardService.createIncompatibleSemanticVersion(
                        new CreateCardSemanticVersionCommand(
                                cardA1.cardId(),
                                targetA1.targetId(),
                                2,
                                targetA3Semantic.revisionNo(),
                                recognitionA3.rubricId(),
                                recognitionA3.revisionNo(),
                                policyV1.policyId(),
                                1,
                                "review/09M/incompat-2-to-3",
                                ADMIN_ID));
        assertThat(cardA2.semanticVersion()).isEqualTo(2);

        // S1-TL-02 Direct SQL negative: forged old_target_revision_no on compatibility_decisions blocked by trigger!
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        """
                                        INSERT INTO learning_compatibility_decisions(
                                            id, old_card_id, old_semantic_version,
                                            new_card_id, new_semantic_version,
                                            target_id, old_target_revision_no, new_target_revision_no,
                                            outcome, evidence_ref, actor_id
                                        )
                                        VALUES (?, ?, 1, ?, 1, ?, 1, 3,
                                                'COMPATIBLE_EDITORIAL_REUSE', 'sql/forged', ?)
                                        """,
                                        UUID.randomUUID(),
                                        cardA1.cardId(),
                                        cardA1.cardId(),
                                        targetA1.targetId(),
                                        ADMIN_ID))
                .isInstanceOf(DataAccessException.class);

        // =========================================================================
        // 09F.01 + S1-TL-01: Character Occurrences, word_character_links & Stroke Verification
        // =========================================================================
        // Wrong character stroke asset rejected
        assertThatThrownBy(
                        () ->
                                occurrenceService.recordWordOccurrences(
                                        new RecordWordOccurrencesCommand(
                                                WORD_A_ID,
                                                1,
                                                List.of(
                                                        new OccurrenceInput(
                                                                0, CHAR_BA_ID, 1, STROKE_SUPP_CLEARED),
                                                        new OccurrenceInput(
                                                                1, CHAR_SUPP_ID, 1, STROKE_SUPP_CLEARED),
                                                        new OccurrenceInput(
                                                                2, CHAR_BA_ID, 1, STROKE_BA_CLEARED)),
                                                ADMIN_ID)))
                .isInstanceOf(LearningValidationException.class)
                .hasMessageContaining("character_revision_media");

        // Valid occurrences for WORD_A ("爸" + U+20000 + "爸") with real verified stroke files
        List<CharacterOccurrenceView> occsA =
                occurrenceService.recordWordOccurrences(
                        new RecordWordOccurrencesCommand(
                                WORD_A_ID,
                                1,
                                List.of(
                                        new OccurrenceInput(0, CHAR_BA_ID, 1, STROKE_BA_CLEARED),
                                        new OccurrenceInput(1, CHAR_SUPP_ID, 1, STROKE_SUPP_CLEARED),
                                        new OccurrenceInput(2, CHAR_BA_ID, 1, null)),
                                ADMIN_ID));
        assertThat(occsA).hasSize(3);
        assertThat(occsA.get(0).snapshotEligibilityStatus())
                .isEqualTo(StrokeEligibilityStatus.ELIGIBLE);
        assertThat(occsA.get(0).liveEligibilityStatus())
                .isEqualTo(StrokeEligibilityStatus.ELIGIBLE);
        assertThat(occsA.get(1).snapshotEligibilityStatus())
                .isEqualTo(StrokeEligibilityStatus.ELIGIBLE);
        assertThat(occsA.get(2).snapshotEligibilityStatus())
                .isEqualTo(StrokeEligibilityStatus.BLOCKED_MISSING_STROKE);

        // Authoritative stroke-count mismatch detected from real HanziWriter JSON (WORD_B: 妈妈)
        List<CharacterOccurrenceView> occsB =
                occurrenceService.recordWordOccurrences(
                        new RecordWordOccurrencesCommand(
                                WORD_B_ID,
                                1,
                                List.of(
                                        new OccurrenceInput(0, CHAR_MA_ID, 1, STROKE_MA_BAD_COUNT),
                                        new OccurrenceInput(1, CHAR_MA_ID, 1, STROKE_MA_BAD_COUNT)),
                                ADMIN_ID));
        assertThat(occsB.get(0).snapshotEligibilityStatus())
                .isEqualTo(StrokeEligibilityStatus.BLOCKED_COUNT_MISMATCH);

        // S1-TL-01 Direct SQL negative: inserting occurrence with wrong word_character_links fails FK
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        """
                                        INSERT INTO learning_character_occurrences(
                                            word_id, word_revision_no, codepoint_position,
                                            character_id, character_revision_no,
                                            eligibility_status, blocking_reason, created_by
                                        )
                                        VALUES (?, 1, 9, ?, 1, 'BLOCKED_MISSING_STROKE', 'sql-test', ?)
                                        """,
                                        WORD_A_ID,
                                        CHAR_BA_ID,
                                        ADMIN_ID))
                .isInstanceOf(DataAccessException.class);

        // =========================================================================
        // 09H.01 + S1-TL-01: Audio Linkage, Exact Reading, Same-Hash Isolation & Live Revocation
        // =========================================================================
        // Wrong-word cleared audio asset REJECTED
        assertThatThrownBy(
                        () ->
                                audioService.linkTargetAudio(
                                        new LinkTargetAudioCommand(
                                                targetA1.targetId(),
                                                1,
                                                ReadingRole.LEXICAL,
                                                "bà ba",
                                                NotationMode.MARKED,
                                                null,
                                                null,
                                                AUDIO_B_CLEARED,
                                                ADMIN_ID)))
                .isInstanceOf(LearningValidationException.class)
                .hasMessageContaining("word_revision_media");

        // Wrong reading for LEXICAL target REJECTED
        assertThatThrownBy(
                        () ->
                                audioService.linkTargetAudio(
                                        new LinkTargetAudioCommand(
                                                targetA1.targetId(),
                                                1,
                                                ReadingRole.LEXICAL,
                                                "mā ma",
                                                NotationMode.MARKED,
                                                null,
                                                null,
                                                AUDIO_A_CLEARED,
                                                ADMIN_ID)))
                .isInstanceOf(LearningValidationException.class)
                .hasMessageContaining("canonicalReading");

        // Same-hash RESTRICTED asset is NOT authorized by cleared asset's SHA-256
        AudioLinkView restrictedSameHash =
                audioService.linkTargetAudio(
                        new LinkTargetAudioCommand(
                                targetA1.targetId(),
                                1,
                                ReadingRole.CONTEXTUAL_SURFACE,
                                "ba4 ba0",
                                NotationMode.NUMBERED,
                                null,
                                null,
                                AUDIO_A_SAME_HASH_RESTRICTED,
                                ADMIN_ID));
        assertThat(restrictedSameHash.snapshotEligibilityStatus())
                .isEqualTo(AudioEligibilityStatus.UNAVAILABLE_REVOKED);
        assertThat(restrictedSameHash.liveEligibilityStatus())
                .isEqualTo(AudioEligibilityStatus.UNAVAILABLE_REVOKED);

        // Valid LEXICAL audio link with real verified bytes (using AUDIO_A_REVOCABLE so we can revoke live!)
        AudioLinkView revocableLink =
                audioService.linkTargetAudio(
                        new LinkTargetAudioCommand(
                                targetA1.targetId(),
                                1,
                                ReadingRole.LEXICAL,
                                "bà ba",
                                NotationMode.MARKED,
                                null,
                                null,
                                AUDIO_A_REVOCABLE,
                                ADMIN_ID));
        assertThat(revocableLink.snapshotEligibilityStatus())
                .isEqualTo(AudioEligibilityStatus.ELIGIBLE);
        assertThat(revocableLink.liveEligibilityStatus())
                .isEqualTo(AudioEligibilityStatus.ELIGIBLE);
        assertThat(revocableLink.verificationEvidenceRef()).startsWith("sha256:");

        // S1-TL-01 Snapshot vs Live separation: revoke media_assets rights AFTER link creation!
        jdbc.update(
                """
                UPDATE media_assets
                SET rights_status = 'RESTRICTED',
                    rights_reason = 'post-link revocation test'
                WHERE id = ?
                """,
                AUDIO_A_REVOCABLE);
        List<AudioLinkView> linksAfterRevoke = audioService.findLinks(targetA1.targetId(), 1);
        AudioLinkView refreshedRevoked =
                linksAfterRevoke.stream()
                        .filter(l -> l.id().equals(revocableLink.id()))
                        .findFirst()
                        .orElseThrow();
        assertThat(refreshedRevoked.snapshotEligibilityStatus())
                .isEqualTo(AudioEligibilityStatus.ELIGIBLE);
        assertThat(refreshedRevoked.liveEligibilityStatus())
                .isEqualTo(AudioEligibilityStatus.UNAVAILABLE_REVOKED);

        // Also verify missing bytes on disk immediately flips live stroke eligibility to CORRUPT!
        Files.delete(staged.strokeBaPath());
        List<CharacterOccurrenceView> occsAfterDelete =
                occurrenceService.findOccurrences(WORD_A_ID, 1);
        assertThat(occsAfterDelete.get(0).snapshotEligibilityStatus())
                .isEqualTo(StrokeEligibilityStatus.ELIGIBLE);
        assertThat(occsAfterDelete.get(0).liveEligibilityStatus())
                .isEqualTo(StrokeEligibilityStatus.BLOCKED_CORRUPT_STROKE);
    }

    private record StagedMediaPaths(Path strokeBaPath) {}

    private static StagedMediaPaths seedSyntheticCatalogAndMedia(
            JdbcTemplate jdbc, TransactionTemplate tx, Path mediaRoot) throws Exception {
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update(
                """
                INSERT INTO identity_users(
                    id, email, username, full_name, password_hash, role, status,
                    email_verified_at, created_at, updated_at
                )
                VALUES (?, 's1-synth@example.test', 's1_synth', 'Synthetic Reviewer',
                        '$2a$10$syntheticHashValueNotRealPassword0000000000000000000000',
                        'ADMIN', 'ACTIVE', ?, ?, ?)
                """,
                ADMIN_ID,
                now,
                now,
                now);

        // Stage real synthetic bytes on disk under mediaRoot matching V17 storage_key layout.
        byte[] audioABytes = "SYNTHETIC_MP3_WORD_A_BABA".getBytes(StandardCharsets.UTF_8);
        byte[] audioBBytes = "SYNTHETIC_MP3_WORD_B_MAMA".getBytes(StandardCharsets.UTF_8);
        byte[] strokeBaBytes =
                "{\"strokes\":[\"s1\",\"s2\",\"s3\",\"s4\",\"s5\",\"s6\",\"s7\",\"s8\"]}"
                        .getBytes(StandardCharsets.UTF_8);
        byte[] strokeSuppBytes = "{\"strokes\":[\"s1\"]}".getBytes(StandardCharsets.UTF_8);
        // Declared stroke_count for 妈 is 6, but payload has only 3 strokes -> BLOCKED_COUNT_MISMATCH!
        byte[] strokeMaBadCountBytes =
                "{\"strokes\":[\"s1\",\"s2\",\"s3\"]}".getBytes(StandardCharsets.UTF_8);

        String audioASha = writeMediaFile(mediaRoot, "audio", "mp3", audioABytes).sha256();
        String audioBSha = writeMediaFile(mediaRoot, "audio", "mp3", audioBBytes).sha256();
        StagedFile strokeBa = writeMediaFile(mediaRoot, "strokes", "json", strokeBaBytes);
        String strokeSuppSha = writeMediaFile(mediaRoot, "strokes", "json", strokeSuppBytes).sha256();
        String strokeMaBadSha =
                writeMediaFile(mediaRoot, "strokes", "json", strokeMaBadCountBytes).sha256();

        jdbc.update(
                """
                INSERT INTO media_objects(id, format, sha256, size_bytes)
                VALUES (?, 'MP3', ?, ?),
                       (?, 'MP3', ?, ?),
                       (?, 'HANZI_WRITER_JSON', ?, ?),
                       (?, 'HANZI_WRITER_JSON', ?, ?),
                       (?, 'HANZI_WRITER_JSON', ?, ?)
                """,
                AUDIO_OBJ_A,
                audioASha,
                audioABytes.length,
                AUDIO_OBJ_B,
                audioBSha,
                audioBBytes.length,
                STROKE_OBJ_BA,
                strokeBa.sha256(),
                strokeBaBytes.length,
                STROKE_OBJ_SUPP,
                strokeSuppSha,
                strokeSuppBytes.length,
                STROKE_OBJ_BAD_COUNT,
                strokeMaBadSha,
                strokeMaBadCountBytes.length);

        // Insert media_assets respecting V17 guard_media_asset() lifecycle (PENDING first, then UPDATE)
        jdbc.update(
                """
                INSERT INTO media_assets(
                    id, object_id, media_type, source_type, provider,
                    source_reference, license_reference, status,
                    review_status, rights_status, created_by, created_at
                )
                VALUES
                    (?, ?, 'AUDIO', 'NATIVE', 'synthetic', 'synth://a1', 'CC0-synth', 'READY', 'PENDING_REVIEW', 'PENDING', ?, ?),
                    (?, ?, 'AUDIO', 'NATIVE', 'synthetic', 'synth://a2', 'CC0-synth', 'READY', 'PENDING_REVIEW', 'PENDING', ?, ?),
                    (?, ?, 'AUDIO', 'NATIVE', 'synthetic', 'synth://b1', 'CC0-synth', 'READY', 'PENDING_REVIEW', 'PENDING', ?, ?),
                    (?, ?, 'AUDIO', 'NATIVE', 'synthetic', 'synth://a3', 'CC0-synth', 'READY', 'PENDING_REVIEW', 'PENDING', ?, ?),
                    (?, ?, 'STROKE_DATA', 'MANUAL', 'synthetic', 'synth://s1', 'CC0-synth', 'READY', 'PENDING_REVIEW', 'PENDING', ?, ?),
                    (?, ?, 'STROKE_DATA', 'MANUAL', 'synthetic', 'synth://s2', 'CC0-synth', 'READY', 'PENDING_REVIEW', 'PENDING', ?, ?),
                    (?, ?, 'STROKE_DATA', 'MANUAL', 'synthetic', 'synth://s3', 'CC0-synth', 'READY', 'PENDING_REVIEW', 'PENDING', ?, ?)
                """,
                AUDIO_A_CLEARED,
                AUDIO_OBJ_A,
                ADMIN_ID,
                now,
                AUDIO_A_REVOCABLE,
                AUDIO_OBJ_A,
                ADMIN_ID,
                now,
                AUDIO_B_CLEARED,
                AUDIO_OBJ_B,
                ADMIN_ID,
                now,
                AUDIO_A_SAME_HASH_RESTRICTED,
                AUDIO_OBJ_A,
                ADMIN_ID,
                now,
                STROKE_BA_CLEARED,
                STROKE_OBJ_BA,
                ADMIN_ID,
                now,
                STROKE_SUPP_CLEARED,
                STROKE_OBJ_SUPP,
                ADMIN_ID,
                now,
                STROKE_MA_BAD_COUNT,
                STROKE_OBJ_BAD_COUNT,
                ADMIN_ID,
                now);

        // Approve and clear all assets initially so V17 word_revision_media/character_revision_media triggers allow linking
        jdbc.update(
                """
                UPDATE media_assets
                SET review_status = 'APPROVED', reviewed_by = ?, reviewed_at = ?, review_reason = 'synth ok',
                    rights_status = 'CLEARED', rights_by = ?, rights_at = ?, rights_reason = 'synth cleared'
                WHERE id IN (?, ?, ?, ?, ?, ?, ?)
                """,
                ADMIN_ID,
                now,
                ADMIN_ID,
                now,
                AUDIO_A_CLEARED,
                AUDIO_A_REVOCABLE,
                AUDIO_B_CLEARED,
                AUDIO_A_SAME_HASH_RESTRICTED,
                STROKE_BA_CLEARED,
                STROKE_SUPP_CLEARED,
                STROKE_MA_BAD_COUNT);

        // Insert characters, character_revisions, and character_revision_media inside ONE transaction (V17 assembly_xid!)
        String suppChar = "\uD840\uDC00";
        tx.executeWithoutResult(
                status -> {
                    jdbc.update(
                            "INSERT INTO characters(id, hanzi) VALUES (?, '爸'), (?, '妈'), (?, ?)",
                            CHAR_BA_ID,
                            CHAR_MA_ID,
                            CHAR_SUPP_ID,
                            suppChar);
                    jdbc.update(
                            """
                            INSERT INTO character_revisions(
                                character_id, revision_no, readings, stroke_count, meaning_vi, created_by
                            )
                            VALUES
                                (?, 1, '[{"pinyin":"bà","meaningVi":"bố"}]'::jsonb, 8, 'bố', ?),
                                (?, 1, '[{"pinyin":"mā","meaningVi":"mẹ"}]'::jsonb, 6, 'mẹ', ?),
                                (?, 1, '[{"pinyin":"yī","meaningVi":"supp"}]'::jsonb, 1, 'supp', ?)
                            """,
                            CHAR_BA_ID,
                            ADMIN_ID,
                            CHAR_MA_ID,
                            ADMIN_ID,
                            CHAR_SUPP_ID,
                            ADMIN_ID);
                    jdbc.update(
                            """
                            INSERT INTO character_revision_media(
                                id, character_id, revision_no, asset_id, media_type, stroke_version
                            )
                            VALUES
                                (?, ?, 1, ?, 'STROKE_DATA', 'v1'),
                                (?, ?, 1, ?, 'STROKE_DATA', 'v1'),
                                (?, ?, 1, ?, 'STROKE_DATA', 'v1')
                            """,
                            UUID.randomUUID(),
                            CHAR_BA_ID,
                            STROKE_BA_CLEARED,
                            UUID.randomUUID(),
                            CHAR_SUPP_ID,
                            STROKE_SUPP_CLEARED,
                            UUID.randomUUID(),
                            CHAR_MA_ID,
                            STROKE_MA_BAD_COUNT);
                });

        // Insert words, word_revisions, word_character_links, and word_revision_media inside ONE transaction!
        tx.executeWithoutResult(
                status -> {
                    jdbc.update("INSERT INTO words(id) VALUES (?), (?)", WORD_A_ID, WORD_B_ID);
                    jdbc.update(
                            """
                            INSERT INTO word_revisions(
                                word_id, revision_no, hanzi, pinyin, meaning_vi,
                                search_hanzi, search_pinyin, search_meaning, created_by
                            )
                            VALUES (?, 1, ?, 'bà ba', 'bố', ?, 'baba', 'bo', ?),
                                   (?, 1, '妈妈', 'mā ma', 'mẹ', '妈妈', 'mama', 'me', ?)
                            """,
                            WORD_A_ID,
                            "爸" + suppChar + "爸",
                            "爸" + suppChar + "爸",
                            ADMIN_ID,
                            WORD_B_ID,
                            ADMIN_ID);
                    jdbc.update(
                            """
                            INSERT INTO word_character_links(
                                word_id, revision_no, position, character_id, character_revision_no, reading
                            )
                            VALUES (?, 1, 0, ?, 1, 'bà'),
                                   (?, 1, 1, ?, 1, 'yī'),
                                   (?, 1, 2, ?, 1, 'ba'),
                                   (?, 1, 0, ?, 1, 'mā'),
                                   (?, 1, 1, ?, 1, 'ma')
                            """,
                            WORD_A_ID,
                            CHAR_BA_ID,
                            WORD_A_ID,
                            CHAR_SUPP_ID,
                            WORD_A_ID,
                            CHAR_BA_ID,
                            WORD_B_ID,
                            CHAR_MA_ID,
                            WORD_B_ID,
                            CHAR_MA_ID);
                    jdbc.update(
                            """
                            INSERT INTO word_revision_media(
                                id, word_id, revision_no, asset_id, media_type, reading, locale, is_default
                            )
                            VALUES
                                (?, ?, 1, ?, 'AUDIO', 'bà ba', 'zh-CN', true),
                                (?, ?, 1, ?, 'AUDIO', 'bà ba', 'zh-CN', false),
                                (?, ?, 1, ?, 'AUDIO', 'bà ba', 'zh-CN', false),
                                (?, ?, 1, ?, 'AUDIO', 'mā ma', 'zh-CN', true)
                            """,
                            UUID.randomUUID(),
                            WORD_A_ID,
                            AUDIO_A_CLEARED,
                            UUID.randomUUID(),
                            WORD_A_ID,
                            AUDIO_A_REVOCABLE,
                            UUID.randomUUID(),
                            WORD_A_ID,
                            AUDIO_A_SAME_HASH_RESTRICTED,
                            UUID.randomUUID(),
                            WORD_B_ID,
                            AUDIO_B_CLEARED);
                });

        // Now revoke AUDIO_A_SAME_HASH_RESTRICTED to RESTRICTED (leaving AUDIO_A_CLEARED with same hash CLEARED!)
        jdbc.update(
                """
                UPDATE media_assets
                SET rights_status = 'RESTRICTED', rights_reason = 'same-hash distinct asset revoked'
                WHERE id = ?
                """,
                AUDIO_A_SAME_HASH_RESTRICTED);

        return new StagedMediaPaths(strokeBa.path());
    }

    private record StagedFile(String sha256, Path path) {}

    private static StagedFile writeMediaFile(
            Path mediaRoot, String folder, String ext, byte[] bytes) throws Exception {
        String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        Path path = mediaRoot.resolve(folder).resolve(sha.substring(0, 2)).resolve(sha + "." + ext);
        Files.createDirectories(path.getParent());
        Files.write(path, bytes);
        return new StagedFile(sha, path);
    }
}
