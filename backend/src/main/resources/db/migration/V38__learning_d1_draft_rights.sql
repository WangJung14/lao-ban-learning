-- Actual draft-scoped rights decisions. No publication or media rights changes.
ALTER TABLE learning_candidate_command_receipts DROP CONSTRAINT learning_candidate_receipts_operation_v37_chk;
ALTER TABLE learning_candidate_command_receipts ADD CONSTRAINT learning_candidate_receipts_operation_v38_chk
 CHECK(operation IN ('VALIDATE','EDITORIAL','RIGHTS','PUBLISH_CHECK','ROLLBACK_CHECK','SIMULATE_PUBLISH','SIMULATE_ROLLBACK','D1_REVIEW','D1_VALIDATE','D1_RIGHTS'));

CREATE TABLE learning_d1_draft_rights (
    id uuid PRIMARY KEY,
    draft_id uuid NOT NULL REFERENCES learning_d1_authoring_drafts(draft_id),
    draft_version bigint NOT NULL CHECK(draft_version BETWEEN 1 AND 9007199254740991),
    learning_release_id uuid NOT NULL,
    content_digest varchar(64) NOT NULL CHECK(content_digest ~ '^[0-9a-f]{64}$'),
    context_digest varchar(64) NOT NULL CHECK(context_digest ~ '^[0-9a-f]{64}$'),
    review_set_digest varchar(64) NOT NULL CHECK(review_set_digest ~ '^[0-9a-f]{64}$'),
    status varchar(10) NOT NULL CHECK(status IN ('PENDING','CLEARED','RESTRICTED')),
    offline_allowed boolean NOT NULL DEFAULT false CHECK(status='CLEARED' OR NOT offline_allowed),
    actor_id uuid NOT NULL REFERENCES identity_users(id),
    evidence_ref text NOT NULL CHECK(length(btrim(evidence_ref)) BETWEEN 1 AND 2000),
    previous_id uuid,
    sequence bigint GENERATED ALWAYS AS IDENTITY UNIQUE,
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    UNIQUE(id,draft_id),
    FOREIGN KEY(previous_id,draft_id) REFERENCES learning_d1_draft_rights(id,draft_id)
);
CREATE INDEX learning_d1_rights_latest ON learning_d1_draft_rights(draft_id,sequence DESC);
CREATE TRIGGER learning_d1_rights_immutable BEFORE UPDATE OR DELETE ON learning_d1_draft_rights
 FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();

CREATE FUNCTION guard_learning_d1_draft_rights() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    PERFORM 1 FROM learning_authoring_drafts WHERE id=NEW.draft_id AND row_version=NEW.draft_version
      AND reserved_release_id=NEW.learning_release_id AND closed_at IS NULL FOR UPDATE;
    IF NOT FOUND THEN RAISE EXCEPTION 'D1 rights must bind exact open draft and reserved release'; END IF;
    IF NEW.previous_id IS DISTINCT FROM (SELECT id FROM learning_d1_draft_rights
        WHERE draft_id=NEW.draft_id ORDER BY sequence DESC LIMIT 1) THEN
        RAISE EXCEPTION 'D1 rights decision CAS failed';
    END IF;
    IF NOT EXISTS(SELECT 1 FROM identity_users u JOIN learning_candidate_duties d ON d.actor_id=u.id
          WHERE u.id=NEW.actor_id AND u.role='ADMIN' AND u.status='ACTIVE' AND d.duty='RIGHTS') THEN
        RAISE EXCEPTION 'D1 rights duty required';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER learning_d1_rights_guard BEFORE INSERT ON learning_d1_draft_rights
 FOR EACH ROW EXECUTE FUNCTION guard_learning_d1_draft_rights();
