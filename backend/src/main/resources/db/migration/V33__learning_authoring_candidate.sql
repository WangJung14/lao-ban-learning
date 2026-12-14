-- Batch 02 / 09S.03: isolated candidate draft bindings. No public learning release or route.
-- Existing V1-V32 migrations remain immutable.
ALTER TABLE release_words ADD CONSTRAINT learning_catalog_word_revision_uk
    UNIQUE (release_id, word_id, revision_no);
ALTER TABLE catalog_release_seals ADD CONSTRAINT learning_catalog_seal_pin_uk
    UNIQUE (release_id, content_digest);
ALTER TABLE learning_card_versions ADD CONSTRAINT learning_draft_card_pin_uk
    UNIQUE (card_id, semantic_version, target_id, target_revision_no);
ALTER TABLE learning_quiz_templates ADD CONSTRAINT learning_draft_template_pin_uk
    UNIQUE (template_id, revision_no, rubric_id, rubric_revision_no, question_kind);

CREATE TABLE learning_authoring_drafts (
    id uuid PRIMARY KEY,
    reserved_release_id uuid NOT NULL UNIQUE,
    level_id uuid NOT NULL REFERENCES levels(id),
    catalog_release_id uuid NOT NULL,
    catalog_digest varchar(64) NOT NULL CHECK (catalog_digest ~ '^[0-9a-f]{64}$'),
    version_code varchar(80) NOT NULL CHECK (version_code ~ '^[A-Za-z0-9][A-Za-z0-9._-]*$'),
    row_version bigint NOT NULL DEFAULT 1 CHECK (row_version BETWEEN 1 AND 9007199254740991),
    created_by uuid NOT NULL REFERENCES identity_users(id),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    closed_at timestamptz,
    UNIQUE (level_id, version_code),
    UNIQUE (id, catalog_release_id),
    FOREIGN KEY (catalog_release_id, level_id) REFERENCES catalog_releases(id, level_id),
    FOREIGN KEY (catalog_release_id, catalog_digest) REFERENCES catalog_release_seals(release_id, content_digest)
);
CREATE UNIQUE INDEX learning_one_open_authoring_draft ON learning_authoring_drafts(level_id)
    WHERE closed_at IS NULL;
CREATE INDEX learning_authoring_catalog_idx ON learning_authoring_drafts(catalog_release_id);

CREATE TABLE learning_authoring_words (
    draft_id uuid NOT NULL,
    catalog_release_id uuid NOT NULL,
    word_id uuid NOT NULL,
    word_revision_no integer NOT NULL,
    target_id uuid NOT NULL,
    target_revision_no integer NOT NULL,
    card_id uuid NOT NULL,
    card_semantic_version integer NOT NULL,
    PRIMARY KEY (draft_id, word_id),
    UNIQUE (draft_id, word_id, target_id, target_revision_no),
    FOREIGN KEY (draft_id, catalog_release_id)
        REFERENCES learning_authoring_drafts(id, catalog_release_id),
    FOREIGN KEY (catalog_release_id, word_id, word_revision_no)
        REFERENCES release_words(release_id, word_id, revision_no),
    FOREIGN KEY (target_id, target_revision_no, word_id, word_revision_no)
        REFERENCES learning_target_revisions(target_id, revision_no, word_id, word_revision_no),
    FOREIGN KEY (card_id, card_semantic_version, target_id, target_revision_no)
        REFERENCES learning_card_versions(card_id, semantic_version, target_id, target_revision_no)
);
CREATE INDEX learning_authoring_words_card_idx ON learning_authoring_words(card_id, card_semantic_version);
CREATE TABLE learning_authoring_quizzes (
    draft_id uuid NOT NULL,
    word_id uuid NOT NULL,
    target_id uuid NOT NULL,
    target_revision_no integer NOT NULL,
    question_kind varchar(32) NOT NULL CHECK (question_kind IN
        ('HANZI_TO_MEANING','MEANING_TO_HANZI','HANZI_TO_PINYIN','AUDIO_TO_HANZI')),
    template_id uuid NOT NULL,
    template_revision_no integer NOT NULL,
    rubric_id uuid NOT NULL,
    rubric_revision_no integer NOT NULL,
    PRIMARY KEY (draft_id, word_id, question_kind),
    FOREIGN KEY (draft_id, word_id, target_id, target_revision_no)
        REFERENCES learning_authoring_words(draft_id, word_id, target_id, target_revision_no),
    FOREIGN KEY (template_id, template_revision_no, rubric_id, rubric_revision_no, question_kind)
        REFERENCES learning_quiz_templates(template_id, revision_no, rubric_id, rubric_revision_no, question_kind),
    FOREIGN KEY (rubric_id, rubric_revision_no, target_id, target_revision_no, question_kind)
        REFERENCES learning_rubric_revisions(rubric_id, revision_no, target_id, target_revision_no, question_kind)
);
CREATE INDEX learning_authoring_quizzes_template_idx ON learning_authoring_quizzes(template_id, template_revision_no);
CREATE TABLE learning_authoring_receipts (
    actor_id uuid NOT NULL REFERENCES identity_users(id),
    operation varchar(12) NOT NULL CHECK (operation IN ('CREATE','APPLY')),
    resource_id uuid NOT NULL,
    request_id uuid NOT NULL,
    payload_digest varchar(64) NOT NULL CHECK (payload_digest ~ '^[0-9a-f]{64}$'),
    draft_id uuid NOT NULL REFERENCES learning_authoring_drafts(id),
    result_version bigint NOT NULL CHECK (result_version BETWEEN 1 AND 9007199254740991),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (actor_id, operation, resource_id, request_id)
);
CREATE INDEX learning_authoring_receipts_draft_idx ON learning_authoring_receipts(draft_id);
CREATE TRIGGER learning_authoring_receipts_immutable BEFORE UPDATE OR DELETE ON learning_authoring_receipts
    FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();

-- Candidate history cannot be deleted, rebound or closed via this migration.
-- Future publication requires a reviewed additive migration, not an ad hoc flag update.
CREATE FUNCTION guard_learning_authoring_draft() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP='DELETE' THEN RAISE EXCEPTION 'Learning draft history cannot be deleted'; END IF;
    IF OLD.closed_at IS NOT NULL OR NEW.closed_at IS DISTINCT FROM OLD.closed_at
       OR NEW.id IS DISTINCT FROM OLD.id
       OR NEW.reserved_release_id IS DISTINCT FROM OLD.reserved_release_id
       OR NEW.level_id IS DISTINCT FROM OLD.level_id
       OR NEW.catalog_release_id IS DISTINCT FROM OLD.catalog_release_id
       OR NEW.catalog_digest IS DISTINCT FROM OLD.catalog_digest
       OR NEW.version_code IS DISTINCT FROM OLD.version_code
       OR NEW.created_by IS DISTINCT FROM OLD.created_by
       OR NEW.created_at IS DISTINCT FROM OLD.created_at
       OR NEW.row_version <> OLD.row_version + 1 THEN
        RAISE EXCEPTION 'Invalid learning draft mutation';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER learning_authoring_draft_guard BEFORE UPDATE OR DELETE ON learning_authoring_drafts
    FOR EACH ROW EXECUTE FUNCTION guard_learning_authoring_draft();

CREATE FUNCTION guard_learning_authoring_member() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE pin uuid;
BEGIN
    IF TG_OP='UPDATE' THEN RAISE EXCEPTION 'Replace draft bindings atomically; no in-place update'; END IF;
    IF TG_OP='DELETE' THEN pin := OLD.draft_id; ELSE pin := NEW.draft_id; END IF;
    PERFORM 1 FROM learning_authoring_drafts WHERE id=pin AND closed_at IS NULL FOR UPDATE;
    IF NOT FOUND THEN RAISE EXCEPTION 'Learning draft is closed or missing'; END IF;
    IF TG_OP='DELETE' THEN RETURN OLD; END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER learning_authoring_word_guard BEFORE INSERT OR UPDATE OR DELETE ON learning_authoring_words
    FOR EACH ROW EXECUTE FUNCTION guard_learning_authoring_member();
CREATE TRIGGER learning_authoring_quiz_guard BEFORE INSERT OR UPDATE OR DELETE ON learning_authoring_quizzes
    FOR EACH ROW EXECUTE FUNCTION guard_learning_authoring_member();
