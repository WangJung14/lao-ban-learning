-- Exact D1 draft editorial evidence. This is not validation approval or distribution rights.
ALTER TABLE learning_candidate_command_receipts DROP CONSTRAINT learning_candidate_receipts_operation_v35_chk;
ALTER TABLE learning_candidate_command_receipts ADD CONSTRAINT learning_candidate_receipts_operation_v37_chk
 CHECK(operation IN ('VALIDATE','EDITORIAL','RIGHTS','PUBLISH_CHECK','ROLLBACK_CHECK','SIMULATE_PUBLISH','SIMULATE_ROLLBACK','D1_REVIEW','D1_VALIDATE'));

CREATE TABLE learning_d1_item_reviews (
    id uuid PRIMARY KEY,
    draft_id uuid NOT NULL REFERENCES learning_d1_authoring_drafts(draft_id),
    draft_version bigint NOT NULL CHECK(draft_version BETWEEN 1 AND 9007199254740991),
    subject_key varchar(64) NOT NULL CHECK(subject_key ~ '^[0-9a-f]{64}$'),
    subject jsonb NOT NULL CHECK(jsonb_typeof(subject)='object'),
    body_digest varchar(64) NOT NULL CHECK(body_digest ~ '^[0-9a-f]{64}$'),
    context_digest varchar(64) NOT NULL CHECK(context_digest ~ '^[0-9a-f]{64}$'),
    reviewer_id uuid NOT NULL REFERENCES identity_users(id),
    decision varchar(8) NOT NULL CHECK(decision IN ('APPROVED','REJECTED')),
    review_digest varchar(64) NOT NULL CHECK(review_digest ~ '^[0-9a-f]{64}$'),
    evidence_ref text NOT NULL CHECK(length(btrim(evidence_ref)) BETWEEN 1 AND 2000),
    sequence bigint GENERATED ALWAYS AS IDENTITY UNIQUE,
    created_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX learning_d1_review_latest ON learning_d1_item_reviews(draft_id,subject_key,sequence DESC);
CREATE TRIGGER learning_d1_reviews_immutable BEFORE UPDATE OR DELETE ON learning_d1_item_reviews
 FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();

CREATE TABLE learning_d1_diagnostic_reports (
    id uuid PRIMARY KEY,
    draft_id uuid NOT NULL REFERENCES learning_d1_authoring_drafts(draft_id),
    draft_version bigint NOT NULL CHECK(draft_version BETWEEN 1 AND 9007199254740991),
    actor_id uuid NOT NULL REFERENCES identity_users(id),
    response jsonb NOT NULL CHECK(jsonb_typeof(response)='object'
      AND response->'valid'='false'::jsonb
      AND response->'validationReportDigest'='null'::jsonb
      AND response->'rightsDigest'='null'::jsonb),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE TRIGGER learning_d1_diagnostics_immutable BEFORE UPDATE OR DELETE ON learning_d1_diagnostic_reports
 FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();

CREATE FUNCTION guard_learning_d1_evidence_version() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    PERFORM 1 FROM learning_authoring_drafts WHERE id=NEW.draft_id
        AND row_version=NEW.draft_version AND closed_at IS NULL FOR UPDATE;
    IF NOT FOUND THEN RAISE EXCEPTION 'D1 evidence must bind current open draft'; END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER learning_d1_review_version_guard BEFORE INSERT ON learning_d1_item_reviews
 FOR EACH ROW EXECUTE FUNCTION guard_learning_d1_evidence_version();
CREATE TRIGGER learning_d1_diagnostic_version_guard BEFORE INSERT ON learning_d1_diagnostic_reports
 FOR EACH ROW EXECUTE FUNCTION guard_learning_d1_evidence_version();
