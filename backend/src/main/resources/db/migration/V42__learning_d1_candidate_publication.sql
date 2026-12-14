-- D1 sealed experimental release, activation log and transactional outbox. No public consumer.
ALTER TABLE learning_candidate_command_receipts DROP CONSTRAINT learning_candidate_receipts_operation_v41_chk;
ALTER TABLE learning_candidate_command_receipts ADD CONSTRAINT learning_candidate_receipts_operation_v42_chk
 CHECK(operation IN ('VALIDATE','EDITORIAL','RIGHTS','PUBLISH_CHECK','ROLLBACK_CHECK','SIMULATE_PUBLISH',
 'SIMULATE_ROLLBACK','D1_REVIEW','D1_VALIDATE','D1_RIGHTS','D1_CANDIDATE_REPORT','D1_CANDIDATE_APPROVAL',
 'D1_CANDIDATE_PUBLISH','D1_CANDIDATE_ROLLBACK'));

CREATE TABLE learning_d1_candidate_releases (
 id uuid PRIMARY KEY,
 draft_id uuid NOT NULL UNIQUE REFERENCES learning_d1_authoring_drafts(draft_id),
 level_id uuid NOT NULL REFERENCES levels(id),
 report_id uuid NOT NULL,
 decision_id uuid NOT NULL,
 actor_id uuid NOT NULL REFERENCES identity_users(id),
 created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 UNIQUE(id,level_id),
 FOREIGN KEY(report_id,draft_id) REFERENCES learning_d1_candidate_validation_reports(id,draft_id),
 FOREIGN KEY(decision_id,report_id) REFERENCES learning_d1_candidate_validation_decisions(id,report_id)
);
CREATE TABLE learning_d1_candidate_activations (
 id uuid PRIMARY KEY,
 level_id uuid NOT NULL REFERENCES levels(id),
 release_id uuid NOT NULL,
 previous_release_id uuid,
 activation_sequence bigint NOT NULL CHECK(activation_sequence BETWEEN 1 AND 9007199254740991),
 action varchar(8) NOT NULL CHECK(action IN ('PUBLISH','ROLLBACK')),
 actor_id uuid NOT NULL REFERENCES identity_users(id),
 distribution_authorized boolean NOT NULL DEFAULT false CHECK(NOT distribution_authorized),
 created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 UNIQUE(level_id,activation_sequence),
 FOREIGN KEY(release_id,level_id) REFERENCES learning_d1_candidate_releases(id,level_id),
 FOREIGN KEY(previous_release_id,level_id) REFERENCES learning_d1_candidate_releases(id,level_id),
 CHECK(previous_release_id IS DISTINCT FROM release_id)
);
CREATE UNIQUE INDEX learning_d1_candidate_publish_once ON learning_d1_candidate_activations(release_id) WHERE action='PUBLISH';
CREATE TABLE learning_d1_candidate_outbox (
 event_id uuid PRIMARY KEY REFERENCES learning_d1_candidate_activations(id),
 event_type varchar(40) NOT NULL CHECK(event_type IN ('D1_CANDIDATE_PUBLISHED','D1_CANDIDATE_ROLLED_BACK')),
 payload jsonb NOT NULL CHECK(jsonb_typeof(payload)='object' AND payload->'distributionAuthorized'='false'::jsonb),
 created_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE TRIGGER learning_d1_candidate_release_immutable BEFORE UPDATE OR DELETE ON learning_d1_candidate_releases
 FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();
CREATE TRIGGER learning_d1_candidate_activation_immutable BEFORE UPDATE OR DELETE ON learning_d1_candidate_activations
 FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();
CREATE TRIGGER learning_d1_candidate_outbox_immutable BEFORE UPDATE OR DELETE ON learning_d1_candidate_outbox
 FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();

-- Defensive database check. The application additionally recomputes full semantic and byte evidence.
CREATE FUNCTION require_d1_candidate_current(p_draft uuid,p_report uuid,p_decision uuid,p_actor uuid) RETURNS void
 LANGUAGE plpgsql AS $$
BEGIN
 IF NOT EXISTS(SELECT 1 FROM identity_users u JOIN learning_candidate_duties d ON d.actor_id=u.id
 WHERE u.id=p_actor AND u.status='ACTIVE' AND u.role='ADMIN' AND d.duty='REHEARSAL')
 THEN RAISE EXCEPTION 'Candidate publication duty required'; END IF;
 IF NOT EXISTS(SELECT 1 FROM learning_authoring_drafts d
 JOIN catalog_releases c ON c.id=d.catalog_release_id AND c.level_id=d.level_id AND c.status='PUBLISHED'
 JOIN learning_d1_candidate_validation_reports r ON r.id=p_report AND r.draft_id=d.id AND r.draft_version=d.row_version
 JOIN learning_d1_candidate_validation_decisions a ON a.id=p_decision AND a.report_id=r.id AND a.result='APPROVED'
 JOIN identity_users au ON au.id=a.reviewer_id AND au.status='ACTIVE' AND au.role='ADMIN'
 JOIN learning_candidate_duties ad ON ad.actor_id=au.id AND ad.duty='REHEARSAL'
 JOIN learning_d1_draft_rights rt ON rt.id=r.rights_id AND rt.status='CLEARED' AND rt.offline_allowed
 JOIN identity_users ru ON ru.id=rt.actor_id AND ru.status='ACTIVE' AND ru.role='ADMIN'
 JOIN learning_candidate_duties rd ON rd.actor_id=ru.id AND rd.duty='RIGHTS'
 WHERE d.id=p_draft AND a.reviewer_id<>p_actor AND rt.actor_id<>p_actor
 AND r.id=(SELECT x.id FROM learning_d1_candidate_validation_reports x WHERE x.draft_id=d.id ORDER BY sequence DESC LIMIT 1)
 AND a.id=(SELECT x.id FROM learning_d1_candidate_validation_decisions x WHERE x.report_id=r.id ORDER BY sequence DESC LIMIT 1)
 AND rt.id=(SELECT x.id FROM learning_d1_draft_rights x WHERE x.draft_id=d.id ORDER BY sequence DESC LIMIT 1)
 AND NOT EXISTS(SELECT 1 FROM learning_d1_materialized_items i JOIN learning_d1_item_reviews ir ON ir.id=i.review_id
 WHERE i.materialization_id=r.materialization_id AND
 (ir.reviewer_id=p_actor OR ir.id IS DISTINCT FROM (SELECT x.id FROM learning_d1_item_reviews x
    WHERE x.draft_id=ir.draft_id AND x.subject_key=ir.subject_key ORDER BY x.sequence DESC LIMIT 1)
 OR NOT EXISTS(SELECT 1 FROM identity_users u JOIN learning_candidate_duties duty ON duty.actor_id=u.id
    WHERE u.id=ir.reviewer_id AND u.status='ACTIVE' AND u.role='ADMIN' AND duty.duty='EDITORIAL'))))
 THEN RAISE EXCEPTION 'Candidate release evidence stale or publication actor not independent'; END IF;
END;
$$;

CREATE FUNCTION guard_d1_candidate_release() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 PERFORM 1 FROM levels WHERE id=NEW.level_id AND NOT archived FOR UPDATE;
 IF NOT FOUND THEN RAISE EXCEPTION 'Candidate level unavailable'; END IF;
 PERFORM 1 FROM learning_authoring_drafts WHERE id=NEW.draft_id AND level_id=NEW.level_id
 AND reserved_release_id=NEW.id AND closed_at IS NULL FOR UPDATE;
 IF NOT FOUND THEN RAISE EXCEPTION 'Candidate release requires exact open draft'; END IF;
 PERFORM require_d1_candidate_current(NEW.draft_id,NEW.report_id,NEW.decision_id,NEW.actor_id);
 RETURN NEW;
END;
$$;
CREATE TRIGGER learning_d1_candidate_release_guard BEFORE INSERT ON learning_d1_candidate_releases
 FOR EACH ROW EXECUTE FUNCTION guard_d1_candidate_release();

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
            WHERE s.draft_id=OLD.id AND r.draft_version=OLD.row_version) AND NOT EXISTS(
            SELECT 1 FROM learning_d1_candidate_releases s JOIN learning_d1_candidate_validation_reports r ON r.id=s.report_id
            WHERE s.draft_id=OLD.id AND r.draft_version=OLD.row_version) THEN
            RAISE EXCEPTION 'Candidate draft requires exact seal before closing';
        END IF;
    ELSIF NEW.row_version<>OLD.row_version+1 OR EXISTS(
        SELECT 1 FROM learning_candidate_seals WHERE draft_id=OLD.id) OR EXISTS(
        SELECT 1 FROM learning_d1_candidate_releases WHERE draft_id=OLD.id) THEN
        RAISE EXCEPTION 'Invalid learning draft version change';
    END IF;
    RETURN NEW;
END;
$$;

CREATE OR REPLACE FUNCTION guard_learning_d1_draft_rights() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    PERFORM 1 FROM learning_authoring_drafts WHERE id=NEW.draft_id AND row_version=NEW.draft_version
      AND reserved_release_id=NEW.learning_release_id AND (closed_at IS NULL OR
      (NEW.status='RESTRICTED' AND NOT NEW.offline_allowed AND EXISTS(
        SELECT 1 FROM learning_d1_candidate_releases s JOIN learning_d1_candidate_validation_reports r ON r.id=s.report_id
        JOIN learning_d1_materializations m ON m.id=r.materialization_id
        WHERE s.draft_id=NEW.draft_id AND m.content_digest=NEW.content_digest
          AND m.context_digest=NEW.context_digest AND m.review_set_digest=NEW.review_set_digest))) FOR UPDATE;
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

CREATE OR REPLACE VIEW learning_d1_audio_candidates AS
SELECT d.id AS draft_id,d.row_version AS draft_version,i.item_id AS reading_id,
 i.revision AS reading_revision,i.body AS reading_body,i.body_digest AS reading_digest,
 m.id AS association_id,a.id AS asset_id,a.row_version AS asset_row_version,r.hanzi,
 o.format,o.sha256,o.size_bytes,
 jsonb_build_object('entityType','WORD','entityId',w.word_id,'revisionNo',w.revision_no,
   'assetId',a.id,'mediaType','AUDIO','reading',m.reading,'locale',m.locale,
   'isDefault',m.is_default,'position',NULL,'altText',NULL,'strokeVersion',NULL,
   'format',o.format,'sha256',o.sha256,'sizeBytes',o.size_bytes,
   'path','media/'||o.sha256||'.mp3') AS catalog
FROM learning_authoring_drafts d
JOIN learning_d1_author_items i ON i.draft_id=d.id AND i.collection='readings' AND i.active
JOIN release_words w ON w.release_id=d.catalog_release_id
 AND w.word_id::text=i.body->'word'->>'id'
 AND w.revision_no::text=i.body->'word'->>'revision'
JOIN word_revisions r ON r.word_id=w.word_id AND r.revision_no=w.revision_no
JOIN word_revision_media m ON m.word_id=w.word_id AND m.revision_no=w.revision_no AND m.media_type='AUDIO'
JOIN media_assets a ON a.id=m.asset_id AND a.status='READY'
 AND a.review_status='APPROVED' AND a.rights_status='CLEARED'
JOIN media_objects o ON o.id=a.object_id AND o.format='MP3' AND o.size_bytes BETWEEN 1 AND 2097152
WHERE (d.closed_at IS NULL OR EXISTS(SELECT 1 FROM learning_d1_candidate_releases s WHERE s.draft_id=d.id)) AND i.body->>'role' IN ('LEXICAL','CONTEXTUAL_SURFACE');


CREATE FUNCTION guard_d1_candidate_activation() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE prior learning_d1_candidate_activations%ROWTYPE; sealed learning_d1_candidate_releases%ROWTYPE;
BEGIN
 PERFORM 1 FROM levels WHERE id=NEW.level_id AND NOT archived FOR UPDATE;
 IF NOT FOUND THEN RAISE EXCEPTION 'Candidate level unavailable'; END IF;
 SELECT * INTO STRICT sealed FROM learning_d1_candidate_releases WHERE id=NEW.release_id AND level_id=NEW.level_id;
 PERFORM 1 FROM learning_authoring_drafts WHERE id=sealed.draft_id AND closed_at IS NOT NULL FOR UPDATE;
 IF NOT FOUND THEN RAISE EXCEPTION 'Candidate release draft not closed'; END IF;
 PERFORM require_d1_candidate_current(sealed.draft_id,sealed.report_id,sealed.decision_id,NEW.actor_id);
 SELECT * INTO prior FROM learning_d1_candidate_activations WHERE level_id=NEW.level_id
 ORDER BY activation_sequence DESC LIMIT 1;
 IF NEW.activation_sequence<>coalesce(prior.activation_sequence,0)+1
 OR NEW.previous_release_id IS DISTINCT FROM prior.release_id
 THEN RAISE EXCEPTION 'Candidate activation CAS failed'; END IF;
 IF NEW.action='ROLLBACK' AND (prior.id IS NULL OR NOT EXISTS(
 SELECT 1 FROM learning_d1_candidate_activations WHERE release_id=NEW.release_id AND action='PUBLISH'))
 THEN RAISE EXCEPTION 'Rollback requires previously published candidate'; END IF;
 RETURN NEW;
END;
$$;
CREATE TRIGGER learning_d1_candidate_activation_guard BEFORE INSERT ON learning_d1_candidate_activations
 FOR EACH ROW EXECUTE FUNCTION guard_d1_candidate_activation();

-- The activation event and outbox are written in the same transaction (no delivery dispatcher).
CREATE FUNCTION enqueue_d1_candidate_activation() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 INSERT INTO learning_d1_candidate_outbox(event_id,event_type,payload)
 VALUES(NEW.id,CASE WHEN NEW.action='PUBLISH' THEN 'D1_CANDIDATE_PUBLISHED' ELSE 'D1_CANDIDATE_ROLLED_BACK' END,
 jsonb_build_object('eventId',NEW.id,'levelId',NEW.level_id,'releaseId',NEW.release_id,
 'previousReleaseId',NEW.previous_release_id,'activationSequence',NEW.activation_sequence,
 'action',NEW.action,'distributionAuthorized',false));
 RETURN NEW;
END;
$$;
CREATE TRIGGER learning_d1_candidate_activation_outbox AFTER INSERT ON learning_d1_candidate_activations
 FOR EACH ROW EXECUTE FUNCTION enqueue_d1_candidate_activation();

CREATE FUNCTION require_d1_candidate_publish_event() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF NOT EXISTS(SELECT 1 FROM learning_d1_candidate_activations a JOIN learning_d1_candidate_outbox o ON o.event_id=a.id
 WHERE a.release_id=NEW.id AND a.action='PUBLISH')
 THEN RAISE EXCEPTION 'Candidate seal requires publish activation and outbox'; END IF;
 RETURN NEW;
END;
$$;
CREATE CONSTRAINT TRIGGER learning_d1_candidate_release_complete AFTER INSERT ON learning_d1_candidate_releases
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION require_d1_candidate_publish_event();
