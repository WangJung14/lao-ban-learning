-- D1 independently reviewed pronunciation evidence. No default grants or publication authority.
CREATE VIEW learning_d1_audio_candidates AS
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
WHERE d.closed_at IS NULL AND i.body->>'role' IN ('LEXICAL','CONTEXTUAL_SURFACE');

CREATE TABLE learning_d1_audio_attestations (
 id uuid PRIMARY KEY,
 draft_id uuid NOT NULL REFERENCES learning_d1_authoring_drafts(draft_id),
 draft_version bigint NOT NULL CHECK(draft_version>0),
 reading_id uuid NOT NULL,
 reading_revision bigint NOT NULL CHECK(reading_revision>0),
 reading_digest varchar(64) NOT NULL CHECK(reading_digest ~ '^[0-9a-f]{64}$'),
 association_id uuid NOT NULL REFERENCES word_revision_media(id),
 asset_id uuid NOT NULL REFERENCES media_assets(id),
 asset_row_version bigint NOT NULL CHECK(asset_row_version>0),
 reviewer_id uuid NOT NULL REFERENCES identity_users(id),
 decision varchar(8) NOT NULL CHECK(decision IN ('APPROVED','REJECTED')),
 evidence_ref text NOT NULL CHECK(length(btrim(evidence_ref)) BETWEEN 1 AND 500),
 request_id uuid NOT NULL,
 request_pin varchar(64) NOT NULL CHECK(request_pin ~ '^[0-9a-f]{64}$'),
 asset_ref jsonb NOT NULL CHECK(jsonb_typeof(asset_ref)='object'),
 previous_id uuid REFERENCES learning_d1_audio_attestations(id),
 sequence bigint GENERATED ALWAYS AS IDENTITY UNIQUE,
 created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 UNIQUE(draft_id,reviewer_id,request_id)
);
CREATE INDEX learning_d1_audio_latest ON learning_d1_audio_attestations
 (draft_id,reading_id,association_id,sequence DESC);
CREATE TRIGGER learning_d1_audio_immutable BEFORE UPDATE OR DELETE ON learning_d1_audio_attestations
 FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();

CREATE FUNCTION guard_learning_d1_audio_attestation() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 PERFORM 1 FROM learning_authoring_drafts WHERE id=NEW.draft_id
   AND row_version=NEW.draft_version AND closed_at IS NULL FOR UPDATE;
 IF NOT FOUND THEN RAISE EXCEPTION 'D1 audio draft stale'; END IF;
 IF NEW.previous_id IS DISTINCT FROM (SELECT id FROM learning_d1_audio_attestations
     WHERE draft_id=NEW.draft_id AND reading_id=NEW.reading_id
       AND association_id=NEW.association_id ORDER BY sequence DESC LIMIT 1) THEN
   RAISE EXCEPTION 'D1 audio decision CAS failed';
 END IF;
 IF NOT EXISTS(SELECT 1 FROM identity_users u JOIN learning_candidate_duties e ON e.actor_id=u.id
    WHERE u.id=NEW.reviewer_id AND u.role='ADMIN' AND u.status='ACTIVE' AND e.duty='EDITORIAL')
 OR EXISTS(SELECT 1 FROM learning_authoring_drafts d WHERE d.id=NEW.draft_id AND d.created_by=NEW.reviewer_id)
 OR EXISTS(SELECT 1 FROM learning_d1_author_items i WHERE i.draft_id=NEW.draft_id AND i.created_by=NEW.reviewer_id)
 OR EXISTS(SELECT 1 FROM learning_authoring_receipts r WHERE r.draft_id=NEW.draft_id AND r.actor_id=NEW.reviewer_id)
 THEN RAISE EXCEPTION 'Independent D1 audio reviewer required'; END IF;
 PERFORM 1 FROM media_assets WHERE id=NEW.asset_id FOR UPDATE;
 IF NOT EXISTS(SELECT 1 FROM learning_d1_audio_candidates c WHERE c.draft_id=NEW.draft_id
     AND c.draft_version=NEW.draft_version AND c.reading_id=NEW.reading_id
     AND c.reading_revision=NEW.reading_revision AND c.reading_digest=NEW.reading_digest
     AND c.association_id=NEW.association_id AND c.asset_id=NEW.asset_id
     AND c.asset_row_version=NEW.asset_row_version AND c.catalog=NEW.asset_ref->'catalog'
     AND NEW.asset_ref->'reading'=c.reading_body->'ref'
     AND NEW.asset_ref->'role'=c.reading_body->'role'
     AND NEW.asset_ref->'context'=c.reading_body->'context'
     AND NEW.asset_ref->>'associationId'=NEW.association_id::text
     AND NEW.asset_ref->>'assetRowVersion'=NEW.asset_row_version::text
     AND NEW.asset_ref->>'attestationDigest' ~ '^[0-9a-f]{64}$')
 THEN RAISE EXCEPTION 'D1 audio evidence binding stale'; END IF;
 RETURN NEW;
END;
$$;
CREATE TRIGGER learning_d1_audio_guard BEFORE INSERT ON learning_d1_audio_attestations
 FOR EACH ROW EXECUTE FUNCTION guard_learning_d1_audio_attestation();

CREATE VIEW learning_d1_current_audio_attestations AS
SELECT a.draft_id,a.reading_id,a.association_id,a.asset_ref
FROM (SELECT DISTINCT ON (draft_id,reading_id,association_id) *
      FROM learning_d1_audio_attestations
      ORDER BY draft_id,reading_id,association_id,sequence DESC) a
JOIN learning_d1_audio_candidates c ON c.draft_id=a.draft_id
 AND c.reading_id=a.reading_id AND c.reading_revision=a.reading_revision
 AND c.reading_digest=a.reading_digest AND c.association_id=a.association_id
 AND c.asset_id=a.asset_id AND c.asset_row_version=a.asset_row_version
 AND c.catalog=a.asset_ref->'catalog'
JOIN identity_users u ON u.id=a.reviewer_id AND u.role='ADMIN' AND u.status='ACTIVE'
JOIN learning_candidate_duties e ON e.actor_id=u.id AND e.duty='EDITORIAL'
WHERE a.decision='APPROVED'
 AND NOT EXISTS(SELECT 1 FROM learning_d1_author_items i WHERE i.draft_id=a.draft_id AND i.created_by=a.reviewer_id)
 AND NOT EXISTS(SELECT 1 FROM learning_authoring_receipts r WHERE r.draft_id=a.draft_id AND r.actor_id=a.reviewer_id);
