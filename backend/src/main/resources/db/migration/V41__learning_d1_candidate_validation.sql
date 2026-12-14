-- Internal C05 evidence only. No active release, public report, download or distribution authority.
ALTER TABLE learning_candidate_command_receipts DROP CONSTRAINT learning_candidate_receipts_operation_v38_chk;
ALTER TABLE learning_candidate_command_receipts ADD CONSTRAINT learning_candidate_receipts_operation_v41_chk
 CHECK(operation IN ('VALIDATE','EDITORIAL','RIGHTS','PUBLISH_CHECK','ROLLBACK_CHECK','SIMULATE_PUBLISH',
 'SIMULATE_ROLLBACK','D1_REVIEW','D1_VALIDATE','D1_RIGHTS','D1_CANDIDATE_REPORT','D1_CANDIDATE_APPROVAL'));

CREATE TABLE learning_d1_candidate_validation_reports (
 id uuid PRIMARY KEY,
 draft_id uuid NOT NULL REFERENCES learning_d1_authoring_drafts(draft_id),
 draft_version bigint NOT NULL CHECK(draft_version>0),
 materialization_id uuid NOT NULL REFERENCES learning_d1_materialization_seals(materialization_id),
 rights_id uuid NOT NULL REFERENCES learning_d1_draft_rights(id),
 actor_id uuid NOT NULL REFERENCES identity_users(id),
 report_digest varchar(64) NOT NULL CHECK(report_digest ~ '^[0-9a-f]{64}$'),
 payload jsonb NOT NULL CHECK(jsonb_typeof(payload)='object'),
 sequence bigint GENERATED ALWAYS AS IDENTITY UNIQUE,
 created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 UNIQUE(id,draft_id)
);
CREATE INDEX learning_d1_candidate_report_latest ON learning_d1_candidate_validation_reports(draft_id,sequence DESC);
CREATE TRIGGER learning_d1_candidate_report_immutable BEFORE UPDATE OR DELETE ON learning_d1_candidate_validation_reports
 FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();

CREATE FUNCTION guard_learning_d1_candidate_report() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 PERFORM 1 FROM learning_authoring_drafts d WHERE d.id=NEW.draft_id AND d.row_version=NEW.draft_version
  AND d.closed_at IS NULL FOR UPDATE;
 IF NOT FOUND THEN RAISE EXCEPTION 'Candidate report draft stale'; END IF;
 IF NOT EXISTS(SELECT 1 FROM learning_d1_materializations m
 JOIN learning_d1_draft_rights r ON r.id=NEW.rights_id AND r.draft_id=m.draft_id
 JOIN learning_authoring_drafts d ON d.id=m.draft_id
 JOIN identity_users u ON u.id=r.actor_id AND u.role='ADMIN' AND u.status='ACTIVE'
 JOIN learning_candidate_duties duty ON duty.actor_id=u.id AND duty.duty='RIGHTS'
 WHERE m.id=NEW.materialization_id AND m.draft_id=NEW.draft_id AND m.draft_version=NEW.draft_version
 AND r.draft_version=m.draft_version AND r.content_digest=m.content_digest
 AND r.context_digest=m.context_digest AND r.review_set_digest=m.review_set_digest
 AND r.status='CLEARED' AND r.offline_allowed AND r.learning_release_id=d.reserved_release_id
 AND r.id=(SELECT x.id FROM learning_d1_draft_rights x WHERE x.draft_id=d.id ORDER BY sequence DESC LIMIT 1)
 AND NEW.payload->>'purpose'='LEARNING_VALIDATION_REPORT_V2_R1'
 AND NEW.payload->>'draftId'=d.id::text AND NEW.payload->>'draftVersion'=d.row_version::text
 AND NEW.payload->>'learningReleaseId'=d.reserved_release_id::text
 AND NEW.payload->>'contentDigest'=m.content_digest AND NEW.payload->>'contextDigest'=m.context_digest
 AND NEW.payload->>'reviewSetDigest'=m.review_set_digest
 AND NEW.payload->'dependency'->>'releaseId'=d.catalog_release_id::text
 AND NEW.payload->'dependency'->>'levelId'=d.level_id::text
 AND NEW.payload->'dependency'->>'contentDigest'=d.catalog_digest)
 THEN RAISE EXCEPTION 'Candidate report pins stale'; END IF;
 RETURN NEW;
END;
$$;
CREATE TRIGGER learning_d1_candidate_report_guard BEFORE INSERT ON learning_d1_candidate_validation_reports
 FOR EACH ROW EXECUTE FUNCTION guard_learning_d1_candidate_report();

CREATE TABLE learning_d1_candidate_validation_decisions (
 id uuid PRIMARY KEY,
 draft_id uuid NOT NULL,
 report_id uuid NOT NULL,
 reviewer_id uuid NOT NULL REFERENCES identity_users(id),
 result varchar(8) NOT NULL CHECK(result IN ('APPROVED','REJECTED')),
 approval_digest varchar(64) CHECK(approval_digest ~ '^[0-9a-f]{64}$'),
 evidence_ref text NOT NULL CHECK(length(btrim(evidence_ref)) BETWEEN 1 AND 2000),
 previous_id uuid,
 sequence bigint GENERATED ALWAYS AS IDENTITY UNIQUE,
 created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 CHECK((result='APPROVED')=(approval_digest IS NOT NULL)),
 FOREIGN KEY(report_id,draft_id) REFERENCES learning_d1_candidate_validation_reports(id,draft_id),
 UNIQUE(id,report_id),
 FOREIGN KEY(previous_id,report_id) REFERENCES learning_d1_candidate_validation_decisions(id,report_id)
);
CREATE INDEX learning_d1_candidate_approval_latest ON learning_d1_candidate_validation_decisions(report_id,sequence DESC);
CREATE TRIGGER learning_d1_candidate_approval_immutable BEFORE UPDATE OR DELETE ON learning_d1_candidate_validation_decisions
 FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();

CREATE FUNCTION guard_learning_d1_candidate_approval() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE report learning_d1_candidate_validation_reports%ROWTYPE;
BEGIN
 SELECT * INTO STRICT report FROM learning_d1_candidate_validation_reports WHERE id=NEW.report_id;
 PERFORM 1 FROM learning_authoring_drafts d WHERE d.id=NEW.draft_id AND d.row_version=report.draft_version
  AND d.closed_at IS NULL FOR UPDATE;
 IF NOT FOUND OR report.id IS DISTINCT FROM (SELECT x.id FROM learning_d1_candidate_validation_reports x
  WHERE x.draft_id=NEW.draft_id ORDER BY sequence DESC LIMIT 1)
 THEN RAISE EXCEPTION 'Candidate report stale'; END IF;
 IF NEW.previous_id IS DISTINCT FROM (SELECT x.id FROM learning_d1_candidate_validation_decisions x
  WHERE x.report_id=NEW.report_id ORDER BY sequence DESC LIMIT 1)
 THEN RAISE EXCEPTION 'Candidate approval CAS failed'; END IF;
 IF NOT EXISTS(SELECT 1 FROM identity_users u JOIN learning_candidate_duties d ON d.actor_id=u.id
  WHERE u.id=NEW.reviewer_id AND u.role='ADMIN' AND u.status='ACTIVE' AND d.duty='REHEARSAL')
 OR NEW.reviewer_id=report.actor_id
 OR EXISTS(SELECT 1 FROM learning_authoring_drafts d WHERE d.id=NEW.draft_id AND d.created_by=NEW.reviewer_id)
 OR EXISTS(SELECT 1 FROM learning_d1_author_items i WHERE i.draft_id=NEW.draft_id AND i.created_by=NEW.reviewer_id)
 OR EXISTS(SELECT 1 FROM learning_authoring_receipts r WHERE r.draft_id=NEW.draft_id AND r.actor_id=NEW.reviewer_id)
 OR EXISTS(SELECT 1 FROM learning_d1_draft_rights r WHERE r.id=report.rights_id AND r.actor_id=NEW.reviewer_id)
 OR EXISTS(SELECT 1 FROM learning_d1_materialized_items i JOIN learning_d1_item_reviews r ON r.id=i.review_id
  WHERE i.materialization_id=report.materialization_id AND r.reviewer_id=NEW.reviewer_id)
 THEN RAISE EXCEPTION 'Independent candidate validation reviewer required'; END IF;
 IF EXISTS(SELECT 1 FROM learning_d1_materialized_items i
 JOIN learning_d1_item_reviews r ON r.id=i.review_id
 WHERE i.materialization_id=report.materialization_id AND
 (r.id IS DISTINCT FROM (SELECT x.id FROM learning_d1_item_reviews x WHERE x.draft_id=r.draft_id
    AND x.subject_key=r.subject_key ORDER BY x.sequence DESC LIMIT 1)
  OR NOT EXISTS(SELECT 1 FROM identity_users u JOIN learning_candidate_duties d ON d.actor_id=u.id
    WHERE u.id=r.reviewer_id AND u.role='ADMIN' AND u.status='ACTIVE' AND d.duty='EDITORIAL')))
 THEN RAISE EXCEPTION 'Candidate item review stale'; END IF;
 IF NOT EXISTS(SELECT 1 FROM learning_d1_draft_rights r JOIN identity_users u ON u.id=r.actor_id
 JOIN learning_candidate_duties d ON d.actor_id=u.id AND d.duty='RIGHTS'
 WHERE r.id=report.rights_id AND r.status='CLEARED' AND r.offline_allowed AND u.role='ADMIN' AND u.status='ACTIVE')
 THEN RAISE EXCEPTION 'Candidate rights actor stale'; END IF;
 IF report.rights_id IS DISTINCT FROM (SELECT r.id FROM learning_d1_draft_rights r
 WHERE r.draft_id=NEW.draft_id ORDER BY sequence DESC LIMIT 1)
 THEN RAISE EXCEPTION 'Candidate rights stale'; END IF;
 RETURN NEW;
END;
$$;
CREATE TRIGGER learning_d1_candidate_approval_guard BEFORE INSERT ON learning_d1_candidate_validation_decisions
 FOR EACH ROW EXECUTE FUNCTION guard_learning_d1_candidate_approval();
