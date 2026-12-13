-- Test-only activation simulation. These are NOT learning release or delivery tables.
-- No production consumer, package builder, entitlement issuer or HTTP route may read them.
ALTER TABLE learning_candidate_command_receipts DROP CONSTRAINT learning_candidate_command_receipts_operation_check;
ALTER TABLE learning_candidate_command_receipts ADD CONSTRAINT learning_candidate_receipts_operation_v35_chk
    CHECK(operation IN ('VALIDATE','EDITORIAL','RIGHTS','PUBLISH_CHECK','ROLLBACK_CHECK','SIMULATE_PUBLISH','SIMULATE_ROLLBACK'));

CREATE TABLE learning_candidate_seals (
    draft_id uuid PRIMARY KEY REFERENCES learning_authoring_drafts(id),
    report_id uuid NOT NULL,
    editorial_id uuid NOT NULL,
    rights_id uuid NOT NULL,
    editorial_duty varchar(16) NOT NULL DEFAULT 'EDITORIAL' CHECK(editorial_duty='EDITORIAL'),
    rights_duty varchar(16) NOT NULL DEFAULT 'RIGHTS' CHECK(rights_duty='RIGHTS'),
    actor_id uuid NOT NULL REFERENCES identity_users(id),
    sealed_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    UNIQUE(draft_id,report_id,editorial_id,rights_id),
    FOREIGN KEY(report_id,draft_id) REFERENCES learning_candidate_reports(id,draft_id),
    FOREIGN KEY(editorial_id,report_id,editorial_duty) REFERENCES learning_candidate_decisions(id,report_id,duty),
    FOREIGN KEY(rights_id,report_id,rights_duty) REFERENCES learning_candidate_decisions(id,report_id,duty)
);
CREATE TABLE learning_candidate_activation_events (
    id uuid PRIMARY KEY,
    level_id uuid NOT NULL REFERENCES levels(id),
    draft_id uuid NOT NULL REFERENCES learning_candidate_seals(draft_id),
    previous_draft_id uuid REFERENCES learning_candidate_seals(draft_id),
    activation_sequence bigint NOT NULL CHECK(activation_sequence BETWEEN 1 AND 9007199254740991),
    action varchar(24) NOT NULL CHECK(action IN ('SIMULATE_PUBLISH','SIMULATE_ROLLBACK')),
    actor_id uuid NOT NULL REFERENCES identity_users(id),
    distribution_authorized boolean NOT NULL DEFAULT false CHECK(NOT distribution_authorized),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    UNIQUE(level_id,activation_sequence),
    CHECK(previous_draft_id IS DISTINCT FROM draft_id)
);
CREATE INDEX learning_candidate_activation_draft_idx ON learning_candidate_activation_events(draft_id);
CREATE TRIGGER learning_candidate_seals_immutable BEFORE UPDATE OR DELETE ON learning_candidate_seals
    FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();
CREATE TRIGGER learning_candidate_activation_immutable BEFORE UPDATE OR DELETE ON learning_candidate_activation_events
    FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();

CREATE FUNCTION guard_learning_candidate_seal() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE current_version bigint;
DECLARE report_row learning_candidate_reports%ROWTYPE;
DECLARE editor_row learning_candidate_decisions%ROWTYPE;
DECLARE rights_row learning_candidate_decisions%ROWTYPE;
BEGIN
    SELECT row_version INTO current_version FROM learning_authoring_drafts
        WHERE id=NEW.draft_id AND closed_at IS NULL FOR UPDATE;
    IF NOT FOUND THEN RAISE EXCEPTION 'Candidate draft is not open'; END IF;
    SELECT * INTO report_row FROM learning_candidate_reports WHERE id=NEW.report_id AND draft_id=NEW.draft_id;
    IF NOT FOUND OR report_row.draft_version<>current_version
       OR report_row.catalog_words<=0 OR report_row.catalog_words<>report_row.bound_words
       OR report_row.bound_words<>report_row.complete_quizzes OR report_row.missing_audio<>0
       OR report_row.missing_stroke<>0 OR report_row.ineligible_assets<>0
       OR NOT report_row.catalog_rights_current
       OR NEW.report_id IS DISTINCT FROM (SELECT id FROM learning_candidate_reports
           WHERE draft_id=NEW.draft_id ORDER BY sequence DESC LIMIT 1) THEN
        RAISE EXCEPTION 'Candidate report is incomplete or stale';
    END IF;
    SELECT * INTO editor_row FROM learning_candidate_decisions
        WHERE id=NEW.editorial_id AND report_id=NEW.report_id AND duty='EDITORIAL';
    IF NOT FOUND OR NOT editor_row.approved THEN RAISE EXCEPTION 'Editorial evidence missing'; END IF;
    SELECT * INTO rights_row FROM learning_candidate_decisions
        WHERE id=NEW.rights_id AND report_id=NEW.report_id AND duty='RIGHTS';
    IF NOT FOUND OR NOT rights_row.approved OR editor_row.actor_id=rights_row.actor_id
       OR NEW.editorial_id IS DISTINCT FROM (SELECT id FROM learning_candidate_decisions
           WHERE report_id=NEW.report_id AND duty='EDITORIAL' ORDER BY sequence DESC LIMIT 1)
       OR NEW.rights_id IS DISTINCT FROM (SELECT id FROM learning_candidate_decisions
           WHERE report_id=NEW.report_id AND duty='RIGHTS' ORDER BY sequence DESC LIMIT 1) THEN
        RAISE EXCEPTION 'Candidate decisions are stale, rejected or not distinct';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER learning_candidate_seal_guard BEFORE INSERT ON learning_candidate_seals
    FOR EACH ROW EXECUTE FUNCTION guard_learning_candidate_seal();

-- Preserve V33 identity and version guards; only a sealed simulation may close.
CREATE OR REPLACE FUNCTION guard_learning_authoring_draft() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP='DELETE' THEN RAISE EXCEPTION 'Learning draft history cannot be deleted'; END IF;
    IF OLD.closed_at IS NOT NULL OR NEW.id IS DISTINCT FROM OLD.id
       OR NEW.reserved_release_id IS DISTINCT FROM OLD.reserved_release_id
       OR NEW.level_id IS DISTINCT FROM OLD.level_id
       OR NEW.catalog_release_id IS DISTINCT FROM OLD.catalog_release_id
       OR NEW.catalog_digest IS DISTINCT FROM OLD.catalog_digest
       OR NEW.version_code IS DISTINCT FROM OLD.version_code
       OR NEW.created_by IS DISTINCT FROM OLD.created_by
       OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'Invalid learning draft mutation';
    END IF;
    IF NEW.closed_at IS NOT NULL THEN
        IF NEW.row_version<>OLD.row_version OR NOT EXISTS(
            SELECT 1 FROM learning_candidate_seals s JOIN learning_candidate_reports r ON r.id=s.report_id
            WHERE s.draft_id=OLD.id AND r.draft_version=OLD.row_version) THEN
            RAISE EXCEPTION 'Candidate draft requires exact seal before closing';
        END IF;
    ELSIF NEW.row_version<>OLD.row_version+1 OR EXISTS(
        SELECT 1 FROM learning_candidate_seals WHERE draft_id=OLD.id) THEN
        RAISE EXCEPTION 'Invalid learning draft version change';
    END IF;
    RETURN NEW;
END;
$$;
CREATE OR REPLACE FUNCTION guard_learning_authoring_member() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE pin uuid;
BEGIN
    IF TG_OP='UPDATE' THEN RAISE EXCEPTION 'Replace draft bindings atomically; no in-place update'; END IF;
    IF TG_OP='DELETE' THEN pin := OLD.draft_id; ELSE pin := NEW.draft_id; END IF;
    PERFORM 1 FROM learning_authoring_drafts WHERE id=pin AND closed_at IS NULL FOR UPDATE;
    IF NOT FOUND OR EXISTS(SELECT 1 FROM learning_candidate_seals WHERE draft_id=pin) THEN
        RAISE EXCEPTION 'Learning draft is closed, sealed or missing';
    END IF;
    IF TG_OP='DELETE' THEN RETURN OLD; END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION guard_learning_candidate_activation() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE last_event learning_candidate_activation_events%ROWTYPE;
BEGIN
    PERFORM 1 FROM levels WHERE id=NEW.level_id AND NOT archived FOR UPDATE;
    IF NOT FOUND THEN RAISE EXCEPTION 'Candidate level missing or archived'; END IF;
    PERFORM 1 FROM learning_authoring_drafts d JOIN learning_candidate_seals s ON s.draft_id=d.id
        WHERE d.id=NEW.draft_id AND d.level_id=NEW.level_id AND d.closed_at IS NOT NULL;
    IF NOT FOUND THEN RAISE EXCEPTION 'Candidate must be sealed and closed in same level'; END IF;
    SELECT * INTO last_event FROM learning_candidate_activation_events
        WHERE level_id=NEW.level_id ORDER BY activation_sequence DESC LIMIT 1;
    IF NEW.activation_sequence<>COALESCE(last_event.activation_sequence,0)+1
       OR NEW.previous_draft_id IS DISTINCT FROM last_event.draft_id THEN
        RAISE EXCEPTION 'Candidate activation CAS failed';
    END IF;
    IF NEW.action='SIMULATE_PUBLISH' AND EXISTS(
        SELECT 1 FROM learning_candidate_activation_events WHERE draft_id=NEW.draft_id) THEN
        RAISE EXCEPTION 'Candidate already activated';
    END IF;
    IF NEW.action='SIMULATE_ROLLBACK' AND (last_event.id IS NULL OR NOT EXISTS(
        SELECT 1 FROM learning_candidate_activation_events WHERE draft_id=NEW.draft_id
            AND level_id=NEW.level_id)) THEN
        RAISE EXCEPTION 'Rollback target must be previously activated';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER learning_candidate_activation_guard BEFORE INSERT ON learning_candidate_activation_events
    FOR EACH ROW EXECUTE FUNCTION guard_learning_candidate_activation();

-- Candidate evidence cannot be amended after closure. These guards protect the
-- test ledger; the production database privilege and writer inventory are still open.
CREATE FUNCTION guard_learning_candidate_report_insert() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    PERFORM 1 FROM learning_authoring_drafts WHERE id=NEW.draft_id AND closed_at IS NULL
        AND row_version=NEW.draft_version FOR UPDATE;
    IF NOT FOUND THEN RAISE EXCEPTION 'Candidate report must bind current open draft'; END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER learning_candidate_report_guard BEFORE INSERT ON learning_candidate_reports
    FOR EACH ROW EXECUTE FUNCTION guard_learning_candidate_report_insert();
CREATE FUNCTION guard_learning_candidate_decision_insert() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    PERFORM 1 FROM learning_authoring_drafts d JOIN learning_candidate_reports r
        ON r.draft_id=d.id AND r.draft_version=d.row_version
        WHERE d.id=NEW.draft_id AND d.closed_at IS NULL AND r.id=NEW.report_id FOR UPDATE OF d;
    IF NOT FOUND OR NEW.report_id IS DISTINCT FROM (SELECT id FROM learning_candidate_reports
        WHERE draft_id=NEW.draft_id ORDER BY sequence DESC LIMIT 1)
       OR NEW.previous_id IS DISTINCT FROM (SELECT id FROM learning_candidate_decisions
        WHERE report_id=NEW.report_id AND duty=NEW.duty ORDER BY sequence DESC LIMIT 1) THEN
        RAISE EXCEPTION 'Candidate decision CAS failed';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER learning_candidate_decision_guard BEFORE INSERT ON learning_candidate_decisions
    FOR EACH ROW EXECUTE FUNCTION guard_learning_candidate_decision_insert();
