-- Sprint 1 Tech Lead Hardening (S1-TL-01, S1-TL-02):
-- Strictly additive migration V32 (zero edits to V1-V31).
-- Enforces DB-level exact association between learning definitions, catalog revisions,
-- media_assets/word_revision_media/character_revision_media, word_character_links,
-- primary target cards, recognition rubrics, and editorial/incompatible compatibility pins.

-- =========================================================================
-- 1. Supporting composite unique keys on existing tables (strictly additive)
-- =========================================================================
ALTER TABLE word_character_links
    ADD CONSTRAINT word_character_links_occurrence_uk
        UNIQUE (word_id, revision_no, position, character_id, character_revision_no);

ALTER TABLE word_revision_media
    ADD CONSTRAINT word_revision_media_exact_uk
        UNIQUE (word_id, revision_no, asset_id, media_type);

ALTER TABLE character_revision_media
    ADD CONSTRAINT character_revision_media_exact_uk
        UNIQUE (character_id, revision_no, asset_id, media_type);

ALTER TABLE learning_targets
    ADD CONSTRAINT learning_targets_id_primary_uk
        UNIQUE (id, is_primary);

ALTER TABLE learning_target_revisions
    ADD CONSTRAINT learning_target_revisions_word_uk
        UNIQUE (target_id, revision_no, word_id, word_revision_no);

ALTER TABLE learning_rubric_revisions
    ADD CONSTRAINT learning_rubric_revisions_exact_uk
        UNIQUE (rubric_id, revision_no, target_id, target_revision_no, question_kind);

ALTER TABLE learning_rubric_revisions
    ADD CONSTRAINT learning_rubric_revisions_kind_uk
        UNIQUE (rubric_id, revision_no, question_kind);

-- =========================================================================
-- 2. S1-TL-01: Exact word/revision audio binding on AUDIO_TO_HANZI rubrics
-- =========================================================================
ALTER TABLE learning_rubric_revisions
    ADD COLUMN word_id uuid NULL,
    ADD COLUMN word_revision_no integer NULL CHECK (word_revision_no IS NULL OR word_revision_no > 0),
    ADD CONSTRAINT learning_rubric_revisions_audio_word_chk CHECK (
        (question_kind = 'AUDIO_TO_HANZI' AND word_id IS NOT NULL AND word_revision_no IS NOT NULL)
        OR (question_kind <> 'AUDIO_TO_HANZI' AND word_id IS NULL AND word_revision_no IS NULL)
    ),
    ADD CONSTRAINT learning_rubric_revisions_target_word_fk
        FOREIGN KEY (target_id, target_revision_no, word_id, word_revision_no)
        REFERENCES learning_target_revisions(target_id, revision_no, word_id, word_revision_no),
    ADD CONSTRAINT learning_rubric_revisions_word_media_fk
        FOREIGN KEY (word_id, word_revision_no, audio_asset_id, audio_media_type)
        REFERENCES word_revision_media(word_id, revision_no, asset_id, media_type);

-- =========================================================================
-- 3. S1-TL-02: Exact kind pin on learning_quiz_templates
-- =========================================================================
ALTER TABLE learning_quiz_templates
    ADD CONSTRAINT learning_quiz_templates_rubric_kind_fk
        FOREIGN KEY (rubric_id, rubric_revision_no, question_kind)
        REFERENCES learning_rubric_revisions(rubric_id, revision_no, question_kind);

-- =========================================================================
-- 4. S1-TL-02: Primary-target-only cards and exact target/revision/recognition rubric pins
-- =========================================================================
ALTER TABLE learning_card_definitions
    ADD COLUMN target_is_primary boolean NOT NULL DEFAULT true CHECK (target_is_primary = true),
    ADD CONSTRAINT learning_card_definitions_primary_target_fk
        FOREIGN KEY (target_id, target_is_primary)
        REFERENCES learning_targets(id, is_primary);

ALTER TABLE learning_card_versions
    ADD COLUMN rubric_question_kind varchar(32) NOT NULL DEFAULT 'HANZI_TO_MEANING'
        CHECK (rubric_question_kind = 'HANZI_TO_MEANING'),
    ADD CONSTRAINT learning_card_versions_rubric_exact_fk
        FOREIGN KEY (rubric_id, rubric_revision_no, target_id, target_revision_no, rubric_question_kind)
        REFERENCES learning_rubric_revisions(rubric_id, revision_no, target_id, target_revision_no, question_kind),
    ADD CONSTRAINT learning_card_versions_card_target_uk
        UNIQUE (card_id, semantic_version, target_id);

-- =========================================================================
-- 5. S1-TL-02: Exact card/target/revision pin on learning_compatibility_decisions
-- =========================================================================
ALTER TABLE learning_compatibility_decisions
    ADD CONSTRAINT learning_compatibility_old_card_target_fk
        FOREIGN KEY (old_card_id, old_semantic_version, target_id)
        REFERENCES learning_card_versions(card_id, semantic_version, target_id),
    ADD CONSTRAINT learning_compatibility_new_card_target_fk
        FOREIGN KEY (new_card_id, new_semantic_version, target_id)
        REFERENCES learning_card_versions(card_id, semantic_version, target_id);

CREATE FUNCTION guard_learning_compatibility_decision() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    old_base_rev integer;
    old_latest_editorial_rev integer;
    old_effective_rev integer;
    new_pinned_rev integer;
BEGIN
    SELECT target_revision_no INTO old_base_rev
        FROM learning_card_versions
        WHERE card_id = NEW.old_card_id
          AND semantic_version = NEW.old_semantic_version
          AND target_id = NEW.target_id;
    IF old_base_rev IS NULL THEN
        RAISE EXCEPTION 'Old card semantic version does not belong to target';
    END IF;

    SELECT MAX(new_target_revision_no) INTO old_latest_editorial_rev
        FROM learning_compatibility_decisions
        WHERE old_card_id = NEW.old_card_id
          AND old_semantic_version = NEW.old_semantic_version
          AND target_id = NEW.target_id
          AND outcome = 'COMPATIBLE_EDITORIAL_REUSE';

    old_effective_rev := GREATEST(old_base_rev, COALESCE(old_latest_editorial_rev, old_base_rev));

    IF NEW.old_target_revision_no <> old_effective_rev THEN
        RAISE EXCEPTION 'old_target_revision_no % does not match effective card target revision %',
            NEW.old_target_revision_no, old_effective_rev;
    END IF;

    IF NEW.outcome = 'INCOMPATIBLE_NEW_VERSION' THEN
        SELECT target_revision_no INTO new_pinned_rev
            FROM learning_card_versions
            WHERE card_id = NEW.new_card_id
              AND semantic_version = NEW.new_semantic_version
              AND target_id = NEW.target_id;
        IF new_pinned_rev IS DISTINCT FROM NEW.new_target_revision_no THEN
            RAISE EXCEPTION 'new_target_revision_no % does not match new card version pinned target revision %',
                NEW.new_target_revision_no, new_pinned_rev;
        END IF;
    END IF;

    RETURN NEW;
END;
$$;

CREATE TRIGGER learning_compatibility_decision_guard
    BEFORE INSERT ON learning_compatibility_decisions
    FOR EACH ROW EXECUTE FUNCTION guard_learning_compatibility_decision();

-- =========================================================================
-- 6. S1-TL-01: Exact word_character_links + character_revision_media binding
--    and snapshot vs live eligibility separation on learning_character_occurrences
-- =========================================================================
ALTER TABLE learning_character_occurrences
    ADD COLUMN snapshot_asset_status varchar(10) NULL,
    ADD COLUMN snapshot_review_status varchar(16) NULL,
    ADD COLUMN snapshot_rights_status varchar(12) NULL,
    ADD COLUMN verification_evidence_ref text NOT NULL DEFAULT '' CHECK (length(verification_evidence_ref) <= 500),
    ADD CONSTRAINT learning_character_occurrences_word_link_fk
        FOREIGN KEY (word_id, word_revision_no, codepoint_position, character_id, character_revision_no)
        REFERENCES word_character_links(word_id, revision_no, position, character_id, character_revision_no),
    ADD CONSTRAINT learning_character_occurrences_char_media_fk
        FOREIGN KEY (character_id, character_revision_no, stroke_asset_id, stroke_media_type)
        REFERENCES character_revision_media(character_id, revision_no, asset_id, media_type);

-- =========================================================================
-- 7. S1-TL-01: Exact word/character revision media binding and snapshot vs live
--    eligibility separation on learning_audio_links
-- =========================================================================
ALTER TABLE learning_audio_links
    ADD COLUMN word_id uuid NULL,
    ADD COLUMN word_revision_no integer NULL CHECK (word_revision_no IS NULL OR word_revision_no > 0),
    ADD COLUMN character_id uuid NULL,
    ADD COLUMN character_revision_no integer NULL CHECK (character_revision_no IS NULL OR character_revision_no > 0),
    ADD COLUMN snapshot_asset_status varchar(10) NULL,
    ADD COLUMN snapshot_review_status varchar(16) NULL,
    ADD COLUMN snapshot_rights_status varchar(12) NULL,
    ADD COLUMN verification_evidence_ref text NOT NULL DEFAULT '' CHECK (length(verification_evidence_ref) <= 500),
    ADD CONSTRAINT learning_audio_links_target_word_fk
        FOREIGN KEY (target_id, target_revision_no, word_id, word_revision_no)
        REFERENCES learning_target_revisions(target_id, revision_no, word_id, word_revision_no),
    ADD CONSTRAINT learning_audio_links_word_media_fk
        FOREIGN KEY (word_id, word_revision_no, audio_asset_id, audio_media_type)
        REFERENCES word_revision_media(word_id, revision_no, asset_id, media_type),
    ADD CONSTRAINT learning_audio_links_char_media_fk
        FOREIGN KEY (character_id, character_revision_no, audio_asset_id, audio_media_type)
        REFERENCES character_revision_media(character_id, revision_no, asset_id, media_type),
    ADD CONSTRAINT learning_audio_links_association_chk CHECK (
        (
            eligibility_status = 'ELIGIBLE'
            AND reading_role IN ('LEXICAL', 'CONTEXTUAL_SURFACE')
            AND word_id IS NOT NULL
            AND word_revision_no IS NOT NULL
            AND character_id IS NULL
            AND character_revision_no IS NULL
        )
        OR (
            eligibility_status = 'ELIGIBLE'
            AND reading_role = 'CHARACTER_REFERENCE'
            AND character_id IS NOT NULL
            AND character_revision_no IS NOT NULL
            AND word_id IS NULL
            AND word_revision_no IS NULL
        )
        OR (eligibility_status <> 'ELIGIBLE')
    );
