-- DEC-WF-05 Sprint 1: Strictly additive learning definition schema (09E.02, 09K.02, 09M.02, 09F.01, 09H.01).
-- Zero modifications to V1-V30 tables; no learner progress, FSRS execution, or publication runtime tables.

-- =========================================================================
-- 09E.02: Learning Targets and Immutable Target Revisions
-- =========================================================================
CREATE TABLE learning_targets (
    id uuid PRIMARY KEY,
    word_id uuid NOT NULL REFERENCES words(id),
    target_code varchar(64) NOT NULL CHECK (target_code ~ '^[a-z0-9][a-z0-9_-]{1,63}$'),
    is_primary boolean NOT NULL DEFAULT true,
    created_by uuid NOT NULL REFERENCES identity_users(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (word_id, target_code),
    UNIQUE (id, word_id)
);

CREATE UNIQUE INDEX learning_targets_one_primary_per_word_idx
    ON learning_targets(word_id)
    WHERE is_primary;

CREATE TRIGGER learning_targets_immutable
    BEFORE UPDATE OR DELETE ON learning_targets
    FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();

CREATE TABLE learning_target_revisions (
    target_id uuid NOT NULL,
    revision_no integer NOT NULL CHECK (revision_no > 0),
    word_id uuid NOT NULL,
    word_revision_no integer NOT NULL CHECK (word_revision_no > 0),
    sense_gloss_vi text NOT NULL CHECK (length(trim(sense_gloss_vi)) BETWEEN 1 AND 500),
    canonical_reading text NOT NULL CHECK (length(trim(canonical_reading)) BETWEEN 1 AND 512),
    context_note text NOT NULL DEFAULT '' CHECK (length(context_note) <= 1000),
    provenance_ref text NOT NULL CHECK (length(trim(provenance_ref)) BETWEEN 1 AND 500),
    semantic_digest varchar(64) NOT NULL CHECK (semantic_digest ~ '^[0-9a-f]{64}$'),
    created_by uuid NOT NULL REFERENCES identity_users(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (target_id, revision_no),
    FOREIGN KEY (target_id, word_id) REFERENCES learning_targets(id, word_id),
    FOREIGN KEY (word_id, word_revision_no) REFERENCES word_revisions(word_id, revision_no)
);

CREATE INDEX learning_target_revisions_word_idx
    ON learning_target_revisions(word_id, word_revision_no);

CREATE TRIGGER learning_target_revisions_immutable
    BEFORE UPDATE OR DELETE ON learning_target_revisions
    FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();

-- =========================================================================
-- 09K.02: Quiz Rubrics, Immutable Rubric Revisions, and Quiz Templates
-- =========================================================================
CREATE TABLE learning_rubrics (
    id uuid PRIMARY KEY,
    target_id uuid NOT NULL REFERENCES learning_targets(id),
    question_kind varchar(32) NOT NULL CHECK (
        question_kind IN (
            'HANZI_TO_MEANING',
            'MEANING_TO_HANZI',
            'HANZI_TO_PINYIN',
            'AUDIO_TO_HANZI'
        )
    ),
    created_by uuid NOT NULL REFERENCES identity_users(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (id, target_id, question_kind)
);

CREATE INDEX learning_rubrics_target_idx ON learning_rubrics(target_id, question_kind);

CREATE TRIGGER learning_rubrics_immutable
    BEFORE UPDATE OR DELETE ON learning_rubrics
    FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();

CREATE TABLE learning_rubric_revisions (
    rubric_id uuid NOT NULL,
    revision_no integer NOT NULL CHECK (revision_no > 0),
    target_id uuid NOT NULL,
    target_revision_no integer NOT NULL CHECK (target_revision_no > 0),
    question_kind varchar(32) NOT NULL CHECK (
        question_kind IN (
            'HANZI_TO_MEANING',
            'MEANING_TO_HANZI',
            'HANZI_TO_PINYIN',
            'AUDIO_TO_HANZI'
        )
    ),
    normalization_version varchar(32) NOT NULL CHECK (length(trim(normalization_version)) BETWEEN 1 AND 32),
    accepted_answers jsonb NOT NULL CHECK (jsonb_typeof(accepted_answers) = 'array' AND jsonb_array_length(accepted_answers) >= 1),
    options_bundle jsonb NOT NULL CHECK (jsonb_typeof(options_bundle) = 'array' AND jsonb_array_length(options_bundle) BETWEEN 2 AND 4),
    audio_asset_id uuid NULL,
    audio_media_type varchar(12) NULL CHECK (audio_media_type IS NULL OR audio_media_type = 'AUDIO'),
    semantic_digest varchar(64) NOT NULL CHECK (semantic_digest ~ '^[0-9a-f]{64}$'),
    created_by uuid NOT NULL REFERENCES identity_users(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (rubric_id, revision_no),
    FOREIGN KEY (rubric_id, target_id, question_kind)
        REFERENCES learning_rubrics(id, target_id, question_kind),
    FOREIGN KEY (target_id, target_revision_no)
        REFERENCES learning_target_revisions(target_id, revision_no),
    FOREIGN KEY (audio_asset_id, audio_media_type)
        REFERENCES media_assets(id, media_type),
    CHECK (
        (question_kind = 'AUDIO_TO_HANZI' AND audio_asset_id IS NOT NULL AND audio_media_type = 'AUDIO')
        OR (question_kind <> 'AUDIO_TO_HANZI' AND audio_asset_id IS NULL AND audio_media_type IS NULL)
    )
);

CREATE INDEX learning_rubric_revisions_target_idx
    ON learning_rubric_revisions(target_id, target_revision_no);

CREATE TRIGGER learning_rubric_revisions_immutable
    BEFORE UPDATE OR DELETE ON learning_rubric_revisions
    FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();

CREATE TABLE learning_quiz_templates (
    template_id uuid NOT NULL,
    revision_no integer NOT NULL CHECK (revision_no > 0),
    mode varchar(32) NOT NULL CHECK (mode = 'M1_PRACTICE'),
    question_kind varchar(32) NOT NULL CHECK (
        question_kind IN (
            'HANZI_TO_MEANING',
            'MEANING_TO_HANZI',
            'HANZI_TO_PINYIN',
            'AUDIO_TO_HANZI'
        )
    ),
    generator_version varchar(32) NOT NULL CHECK (length(trim(generator_version)) BETWEEN 1 AND 32),
    rubric_id uuid NOT NULL,
    rubric_revision_no integer NOT NULL CHECK (rubric_revision_no > 0),
    stimulus_contract jsonb NOT NULL CHECK (jsonb_typeof(stimulus_contract) = 'object'),
    distractor_policy jsonb NOT NULL CHECK (jsonb_typeof(distractor_policy) = 'object'),
    semantic_digest varchar(64) NOT NULL CHECK (semantic_digest ~ '^[0-9a-f]{64}$'),
    created_by uuid NOT NULL REFERENCES identity_users(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (template_id, revision_no),
    FOREIGN KEY (rubric_id, rubric_revision_no)
        REFERENCES learning_rubric_revisions(rubric_id, revision_no)
);

CREATE INDEX learning_quiz_templates_rubric_idx
    ON learning_quiz_templates(rubric_id, rubric_revision_no);

CREATE TRIGGER learning_quiz_templates_immutable
    BEFORE UPDATE OR DELETE ON learning_quiz_templates
    FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();

-- =========================================================================
-- 09M.02: Review Policies, Card Definitions, Semantic Versions, Compatibility
-- =========================================================================
CREATE TABLE learning_review_policies (
    policy_id uuid NOT NULL,
    revision_no integer NOT NULL CHECK (revision_no > 0),
    algorithm_name varchar(32) NOT NULL CHECK (algorithm_name = 'FSRS-6'),
    library_pin varchar(64) NOT NULL CHECK (library_pin = 'ts-fsrs@5.4.2'),
    target_retention numeric(4, 2) NOT NULL CHECK (target_retention = 0.90),
    policy_schema_version varchar(32) NOT NULL CHECK (length(trim(policy_schema_version)) BETWEEN 1 AND 32),
    policy_document jsonb NOT NULL CHECK (jsonb_typeof(policy_document) = 'object'),
    semantic_digest varchar(64) NOT NULL CHECK (semantic_digest ~ '^[0-9a-f]{64}$'),
    created_by uuid NOT NULL REFERENCES identity_users(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (policy_id, revision_no)
);

CREATE TRIGGER learning_review_policies_immutable
    BEFORE UPDATE OR DELETE ON learning_review_policies
    FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();

CREATE TABLE learning_card_definitions (
    id uuid PRIMARY KEY,
    target_id uuid NOT NULL REFERENCES learning_targets(id),
    direction_code varchar(32) NOT NULL CHECK (direction_code = 'RECOGNIZE_MEANING'),
    created_by uuid NOT NULL REFERENCES identity_users(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (target_id, direction_code),
    UNIQUE (id, target_id)
);

CREATE TRIGGER learning_card_definitions_immutable
    BEFORE UPDATE OR DELETE ON learning_card_definitions
    FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();

CREATE TABLE learning_card_versions (
    card_id uuid NOT NULL,
    semantic_version integer NOT NULL CHECK (semantic_version > 0),
    target_id uuid NOT NULL,
    target_revision_no integer NOT NULL CHECK (target_revision_no > 0),
    rubric_id uuid NOT NULL,
    rubric_revision_no integer NOT NULL CHECK (rubric_revision_no > 0),
    review_policy_id uuid NOT NULL,
    review_policy_revision_no integer NOT NULL CHECK (review_policy_revision_no > 0),
    semantic_digest varchar(64) NOT NULL CHECK (semantic_digest ~ '^[0-9a-f]{64}$'),
    created_by uuid NOT NULL REFERENCES identity_users(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (card_id, semantic_version),
    FOREIGN KEY (card_id, target_id)
        REFERENCES learning_card_definitions(id, target_id),
    FOREIGN KEY (target_id, target_revision_no)
        REFERENCES learning_target_revisions(target_id, revision_no),
    FOREIGN KEY (rubric_id, rubric_revision_no)
        REFERENCES learning_rubric_revisions(rubric_id, revision_no),
    FOREIGN KEY (review_policy_id, review_policy_revision_no)
        REFERENCES learning_review_policies(policy_id, revision_no)
);

CREATE INDEX learning_card_versions_target_idx
    ON learning_card_versions(target_id, target_revision_no);

CREATE TRIGGER learning_card_versions_immutable
    BEFORE UPDATE OR DELETE ON learning_card_versions
    FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();

CREATE TABLE learning_compatibility_decisions (
    id uuid PRIMARY KEY,
    old_card_id uuid NOT NULL,
    old_semantic_version integer NOT NULL CHECK (old_semantic_version > 0),
    new_card_id uuid NOT NULL,
    new_semantic_version integer NOT NULL CHECK (new_semantic_version > 0),
    target_id uuid NOT NULL,
    old_target_revision_no integer NOT NULL CHECK (old_target_revision_no > 0),
    new_target_revision_no integer NOT NULL CHECK (new_target_revision_no > 0),
    outcome varchar(32) NOT NULL CHECK (
        outcome IN ('COMPATIBLE_EDITORIAL_REUSE', 'INCOMPATIBLE_NEW_VERSION')
    ),
    evidence_ref text NOT NULL CHECK (length(trim(evidence_ref)) BETWEEN 1 AND 500),
    actor_id uuid NOT NULL REFERENCES identity_users(id),
    decided_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (old_card_id, old_semantic_version)
        REFERENCES learning_card_versions(card_id, semantic_version),
    FOREIGN KEY (new_card_id, new_semantic_version)
        REFERENCES learning_card_versions(card_id, semantic_version),
    FOREIGN KEY (target_id, old_target_revision_no)
        REFERENCES learning_target_revisions(target_id, revision_no),
    FOREIGN KEY (target_id, new_target_revision_no)
        REFERENCES learning_target_revisions(target_id, revision_no),
    CHECK (
        (
            outcome = 'COMPATIBLE_EDITORIAL_REUSE'
            AND old_card_id = new_card_id
            AND old_semantic_version = new_semantic_version
            AND new_target_revision_no > old_target_revision_no
        )
        OR (
            outcome = 'INCOMPATIBLE_NEW_VERSION'
            AND old_card_id = new_card_id
            AND new_semantic_version > old_semantic_version
        )
    )
);

CREATE INDEX learning_compatibility_decisions_card_idx
    ON learning_compatibility_decisions(old_card_id, old_semantic_version, decided_at);

CREATE TRIGGER learning_compatibility_decisions_immutable
    BEFORE UPDATE OR DELETE ON learning_compatibility_decisions
    FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();

-- =========================================================================
-- 09F.01: Character Occurrences and Stroke Eligibility
-- =========================================================================
CREATE TABLE learning_character_occurrences (
    word_id uuid NOT NULL,
    word_revision_no integer NOT NULL CHECK (word_revision_no > 0),
    codepoint_position integer NOT NULL CHECK (codepoint_position >= 0),
    character_id uuid NOT NULL,
    character_revision_no integer NOT NULL CHECK (character_revision_no > 0),
    stroke_asset_id uuid NULL,
    stroke_media_type varchar(12) NULL CHECK (
        stroke_media_type IS NULL OR stroke_media_type = 'STROKE_DATA'
    ),
    declared_stroke_count integer NULL CHECK (
        declared_stroke_count IS NULL OR declared_stroke_count BETWEEN 1 AND 64
    ),
    eligibility_status varchar(32) NOT NULL CHECK (
        eligibility_status IN (
            'ELIGIBLE',
            'BLOCKED_MISSING_STROKE',
            'BLOCKED_CORRUPT_STROKE',
            'BLOCKED_RIGHTS_PENDING',
            'BLOCKED_COUNT_MISMATCH'
        )
    ),
    blocking_reason text NOT NULL DEFAULT '' CHECK (length(blocking_reason) <= 500),
    created_by uuid NOT NULL REFERENCES identity_users(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (word_id, word_revision_no, codepoint_position),
    FOREIGN KEY (word_id, word_revision_no)
        REFERENCES word_revisions(word_id, revision_no),
    FOREIGN KEY (character_id, character_revision_no)
        REFERENCES character_revisions(character_id, revision_no),
    FOREIGN KEY (stroke_asset_id, stroke_media_type)
        REFERENCES media_assets(id, media_type),
    CHECK (
        (
            eligibility_status = 'ELIGIBLE'
            AND stroke_asset_id IS NOT NULL
            AND stroke_media_type = 'STROKE_DATA'
            AND declared_stroke_count IS NOT NULL
            AND blocking_reason = ''
        )
        OR (
            eligibility_status <> 'ELIGIBLE'
            AND length(trim(blocking_reason)) > 0
        )
    )
);

CREATE INDEX learning_character_occurrences_char_idx
    ON learning_character_occurrences(character_id, character_revision_no);

CREATE TRIGGER learning_character_occurrences_immutable
    BEFORE UPDATE OR DELETE ON learning_character_occurrences
    FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();

-- =========================================================================
-- 09H.01: Audio Asset Eligibility and Exact Reading Linkage
-- =========================================================================
CREATE TABLE learning_audio_links (
    id uuid PRIMARY KEY,
    target_id uuid NOT NULL,
    target_revision_no integer NOT NULL CHECK (target_revision_no > 0),
    reading_role varchar(24) NOT NULL CHECK (
        reading_role IN ('LEXICAL', 'CONTEXTUAL_SURFACE', 'CHARACTER_REFERENCE')
    ),
    reading_display text NOT NULL CHECK (length(trim(reading_display)) BETWEEN 1 AND 512),
    canonical_reading_key text NOT NULL CHECK (length(trim(canonical_reading_key)) BETWEEN 1 AND 512),
    audio_asset_id uuid NULL,
    audio_media_type varchar(12) NULL CHECK (
        audio_media_type IS NULL OR audio_media_type = 'AUDIO'
    ),
    asset_object_sha256 varchar(64) NULL CHECK (
        asset_object_sha256 IS NULL OR asset_object_sha256 ~ '^[0-9a-f]{64}$'
    ),
    eligibility_status varchar(32) NOT NULL CHECK (
        eligibility_status IN (
            'ELIGIBLE',
            'UNAVAILABLE_MISSING',
            'UNAVAILABLE_CORRUPT',
            'UNAVAILABLE_REVOKED',
            'UNAVAILABLE_RIGHTS_PENDING',
            'UNAVAILABLE_UNAPPROVED'
        )
    ),
    unavailable_reason text NOT NULL DEFAULT '' CHECK (length(unavailable_reason) <= 500),
    created_by uuid NOT NULL REFERENCES identity_users(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (target_id, target_revision_no)
        REFERENCES learning_target_revisions(target_id, revision_no),
    FOREIGN KEY (audio_asset_id, audio_media_type)
        REFERENCES media_assets(id, media_type),
    UNIQUE (target_id, target_revision_no, reading_role, canonical_reading_key),
    CHECK (
        (
            eligibility_status = 'ELIGIBLE'
            AND audio_asset_id IS NOT NULL
            AND audio_media_type = 'AUDIO'
            AND asset_object_sha256 IS NOT NULL
            AND unavailable_reason = ''
        )
        OR (
            eligibility_status <> 'ELIGIBLE'
            AND length(trim(unavailable_reason)) > 0
        )
    )
);

CREATE INDEX learning_audio_links_asset_idx ON learning_audio_links(audio_asset_id);

CREATE TRIGGER learning_audio_links_immutable
    BEFORE UPDATE OR DELETE ON learning_audio_links
    FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();
