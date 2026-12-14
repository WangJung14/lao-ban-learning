-- Read-only operator report. Pass an actual D1 draft UUID with psql -v draft_id=...
-- This reports current database pins, not physical audio quality, rights approval or release readiness.
WITH chosen AS (
 SELECT d.id,d.row_version,d.catalog_release_id,d.catalog_digest,d.closed_at,
        r.status AS catalog_status
 FROM learning_authoring_drafts d
 JOIN learning_d1_authoring_drafts x ON x.draft_id=d.id
 JOIN catalog_releases r ON r.id=d.catalog_release_id
 WHERE d.id=CAST(:'draft_id' AS uuid)
), active_items AS (
 SELECT i.* FROM learning_d1_author_items i JOIN chosen d ON d.id=i.draft_id
 WHERE i.active
), words AS (
 SELECT w.word_id,w.revision_no,r.hanzi
 FROM chosen d JOIN release_words w ON w.release_id=d.catalog_release_id
 JOIN word_revisions r ON r.word_id=w.word_id AND r.revision_no=w.revision_no
), readings AS (
 SELECT * FROM active_items WHERE collection='readings'
 AND body->>'role'='LEXICAL'
), candidates AS (
 SELECT c.*,a.source_type,o.storage_key,
        l.id AS previous_decision_id,l.decision AS previous_decision,
        v.asset_ref IS NOT NULL AS current_attestation
 FROM chosen d JOIN learning_d1_audio_candidates c ON c.draft_id=d.id
 JOIN media_assets a ON a.id=c.asset_id
 JOIN media_objects o ON o.id=a.object_id
 LEFT JOIN LATERAL (
   SELECT id,decision FROM learning_d1_audio_attestations x
   WHERE x.draft_id=c.draft_id AND x.reading_id=c.reading_id
     AND x.association_id=c.association_id ORDER BY sequence DESC LIMIT 1
 ) l ON true
 LEFT JOIN learning_d1_current_audio_attestations v
  ON v.draft_id=c.draft_id AND v.reading_id=c.reading_id
  AND v.association_id=c.association_id
), word_coverage AS (
 SELECT w.*,
 (SELECT count(*) FROM readings i WHERE i.body->'word'->>'id'=w.word_id::text
  AND i.body->'word'->>'revision'=w.revision_no::text) AS lexical_readings,
 (SELECT count(*) FROM candidates c WHERE c.catalog->>'entityId'=w.word_id::text
  AND c.catalog->>'revisionNo'=w.revision_no::text AND c.reading_body->>'role'='LEXICAL') AS eligible_audio,
 (SELECT count(*) FROM candidates c WHERE c.catalog->>'entityId'=w.word_id::text
  AND c.catalog->>'revisionNo'=w.revision_no::text AND c.reading_body->>'role'='LEXICAL'
  AND c.current_attestation) AS attested_audio
 FROM words w
), conflicts AS (
 SELECT i.collection,i.item_id,i.revision,t.id AS legacy_id,
 CASE WHEN t.id=i.item_id THEN 'SAME_ID' ELSE 'PRIMARY_WORD_OR_CODE' END AS reason
 FROM active_items i JOIN learning_targets t ON i.collection='targets'
 AND (t.id=i.item_id OR (t.word_id::text=i.body->'word'->>'id'
  AND (t.is_primary OR t.target_code=i.body->>'targetCode')))
 UNION ALL
 SELECT i.collection,i.item_id,i.revision,r.id,'SAME_ID'
 FROM active_items i JOIN learning_rubrics r ON i.collection='rubrics' AND r.id=i.item_id
 UNION ALL
 SELECT DISTINCT i.collection,i.item_id,i.revision,t.template_id,'SAME_ID'
 FROM active_items i JOIN learning_quiz_templates t ON i.collection='templates'
 AND t.template_id=i.item_id
 UNION ALL
 SELECT i.collection,i.item_id,i.revision,c.id,
 CASE WHEN c.id=i.item_id THEN 'SAME_ID' ELSE 'PRIMARY_TARGET' END
 FROM active_items i JOIN learning_card_definitions c ON i.collection='cards'
 AND (c.id=i.item_id OR c.target_id::text=i.body->'target'->>'id')
 UNION ALL
 SELECT DISTINCT i.collection,i.item_id,i.revision,p.policy_id,'SAME_ID'
 FROM active_items i JOIN learning_review_policies p ON i.collection='policies'
 AND p.policy_id=i.item_id
)
SELECT jsonb_build_object(
 'schemaVersion','d1-mvp-preflight-1',
 'draftFound',EXISTS(SELECT 1 FROM chosen),
 'draft',(SELECT to_jsonb(d) FROM chosen d),
 'catalogWords',(SELECT count(*) FROM words),
 'wordsMissingLexicalReading',(SELECT count(*) FROM word_coverage WHERE lexical_readings<>1),
 'wordsMissingEligibleAudio',(SELECT count(*) FROM word_coverage WHERE eligible_audio=0),
 'wordsMissingCurrentAttestation',(SELECT count(*) FROM word_coverage WHERE attested_audio=0),
 'eligibleAudioCandidates',(SELECT count(*) FROM candidates),
 'currentAttestations',(SELECT count(*) FROM candidates WHERE current_attestation),
 'legacyConflictCount',(SELECT count(*) FROM conflicts),
 'wordBlockers',coalesce((SELECT jsonb_agg(to_jsonb(w) ORDER BY word_id)
 FROM word_coverage w WHERE lexical_readings<>1 OR eligible_audio=0 OR attested_audio=0),'[]'::jsonb),
 'audioQueue',coalesce((SELECT jsonb_agg(jsonb_build_object(
 'readingId',reading_id,'readingRevision',reading_revision,'readingDigest',reading_digest,
 'draftVersion',draft_version,'hanzi',hanzi,'reading',reading_body->>'displayPinyin',
 'role',reading_body->>'role','context',reading_body->'context',
 'catalogReading',catalog->>'reading','associationId',association_id,
 'assetId',asset_id,'assetRowVersion',asset_row_version,'sha256',sha256,
 'sizeBytes',size_bytes,'sourceType',source_type,'storageKey',storage_key,
 'previousDecisionId',previous_decision_id,'previousDecision',previous_decision,
 'currentAttestation',current_attestation) ORDER BY reading_id,association_id)
 FROM candidates),'[]'::jsonb),
 'legacyConflicts',coalesce((SELECT jsonb_agg(to_jsonb(c) ORDER BY collection,item_id,legacy_id)
 FROM conflicts c),'[]'::jsonb),
 'physicalBytesVerified',false,'linguisticSignoff',false,'publicationEligible',false
)::text;
