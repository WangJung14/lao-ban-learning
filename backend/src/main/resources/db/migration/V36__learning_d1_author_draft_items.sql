-- D1 authoring commands are mutable draft membership over immutable author bodies.
-- Reuse V33 draft root, receipt, version and audit. Do not materialize unreviewed
-- D1 definitions into V31/V32 or let V35 simulations consume them.
CREATE TABLE learning_d1_authoring_drafts (
    draft_id uuid PRIMARY KEY REFERENCES learning_authoring_drafts(id)
);
CREATE TRIGGER learning_d1_authoring_drafts_immutable
    BEFORE UPDATE OR DELETE ON learning_d1_authoring_drafts
    FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();

CREATE TABLE learning_d1_author_items (
    draft_id uuid NOT NULL REFERENCES learning_d1_authoring_drafts(draft_id),
    collection varchar(20) NOT NULL CHECK (collection IN
        ('targets','readings','rubrics','templates','cards','policies','compatibility')),
    item_id uuid NOT NULL,
    revision bigint NOT NULL CHECK (revision BETWEEN 1 AND 9007199254740991),
    body jsonb NOT NULL CHECK (jsonb_typeof(body)='object'),
    body_digest varchar(64) NOT NULL CHECK (body_digest ~ '^[0-9a-f]{64}$'),
    active boolean NOT NULL DEFAULT true,
    created_by uuid NOT NULL REFERENCES identity_users(id),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY(draft_id,collection,item_id,revision)
);
CREATE UNIQUE INDEX learning_d1_current_member ON learning_d1_author_items(draft_id,collection,item_id)
    WHERE active;

CREATE FUNCTION guard_learning_d1_author_item() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    previous_revision bigint;
    ref jsonb;
BEGIN
    IF TG_OP='DELETE' THEN RAISE EXCEPTION 'D1 author history cannot be deleted'; END IF;
    PERFORM 1 FROM learning_authoring_drafts WHERE id=NEW.draft_id AND closed_at IS NULL FOR UPDATE;
    IF NOT FOUND THEN RAISE EXCEPTION 'D1 draft is closed or missing'; END IF;
    IF TG_OP='UPDATE' THEN
        IF NOT OLD.active OR NEW.active OR (to_jsonb(NEW)-'active') IS DISTINCT FROM (to_jsonb(OLD)-'active') THEN
            RAISE EXCEPTION 'Only deactivation of a current D1 member is allowed';
        END IF;
        RETURN NEW;
    END IF;
    ref := CASE WHEN NEW.collection='compatibility' THEN NEW.body->'card' ELSE NEW.body->'ref' END;
    IF NOT NEW.active OR ref->>'id' IS DISTINCT FROM NEW.item_id::text
       OR (CASE WHEN NEW.collection IN ('cards','compatibility') THEN ref->>'semanticVersion'
                ELSE ref->>'revision' END) IS DISTINCT FROM NEW.revision::text THEN
        RAISE EXCEPTION 'D1 author body must match exact identity and revision';
    END IF;
    SELECT max(revision) INTO previous_revision FROM learning_d1_author_items
        WHERE draft_id=NEW.draft_id AND collection=NEW.collection AND item_id=NEW.item_id;
    IF previous_revision IS NOT NULL AND NEW.revision<=previous_revision THEN
        RAISE EXCEPTION 'D1 item revision must advance';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER learning_d1_author_item_guard
    BEFORE INSERT OR UPDATE OR DELETE ON learning_d1_author_items
    FOR EACH ROW EXECUTE FUNCTION guard_learning_d1_author_item();

CREATE FUNCTION guard_learning_d1_draft_registration() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    PERFORM 1 FROM learning_authoring_drafts WHERE id=NEW.draft_id AND closed_at IS NULL
        AND row_version=1 FOR UPDATE;
    IF NOT FOUND OR EXISTS(SELECT 1 FROM learning_authoring_words WHERE draft_id=NEW.draft_id) THEN
        RAISE EXCEPTION 'D1 mode requires empty new draft';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER learning_d1_registration_guard BEFORE INSERT ON learning_d1_authoring_drafts
    FOR EACH ROW EXECUTE FUNCTION guard_learning_d1_draft_registration();

CREATE FUNCTION reject_d1_legacy_authoring() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE pin uuid;
BEGIN
    IF TG_OP='DELETE' THEN pin:=OLD.draft_id; ELSE pin:=NEW.draft_id; END IF;
    PERFORM 1 FROM learning_authoring_drafts WHERE id=pin FOR UPDATE;
    IF EXISTS(SELECT 1 FROM learning_d1_authoring_drafts WHERE draft_id=pin) THEN
        RAISE EXCEPTION 'D1 drafts cannot use legacy selection or simulated seal';
    END IF;
    IF TG_OP='DELETE' THEN RETURN OLD; END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER learning_d1_no_legacy_words BEFORE INSERT OR UPDATE OR DELETE ON learning_authoring_words
    FOR EACH ROW EXECUTE FUNCTION reject_d1_legacy_authoring();
CREATE TRIGGER learning_d1_no_legacy_quizzes BEFORE INSERT OR UPDATE OR DELETE ON learning_authoring_quizzes
    FOR EACH ROW EXECUTE FUNCTION reject_d1_legacy_authoring();
CREATE TRIGGER learning_d1_no_candidate_seal BEFORE INSERT ON learning_candidate_seals
    FOR EACH ROW EXECUTE FUNCTION reject_d1_legacy_authoring();
