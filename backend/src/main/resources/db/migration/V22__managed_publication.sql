-- Enable managed activation only for a closed, sealed, explicitly authorized snapshot.
CREATE OR REPLACE FUNCTION guard_managed_release_activation() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF EXISTS(SELECT 1 FROM catalog_release_seals WHERE release_id=OLD.id)
       OR EXISTS(SELECT 1 FROM content_level_drafts WHERE release_id=OLD.id) THEN
        IF NEW.id IS DISTINCT FROM OLD.id OR NEW.level_id IS DISTINCT FROM OLD.level_id
           OR NEW.version IS DISTINCT FROM OLD.version THEN
            RAISE EXCEPTION 'Release identity is immutable';
        END IF;
        IF NEW.status IS DISTINCT FROM OLD.status THEN
            IF NOT ((OLD.status IN ('DRAFT','RETIRED') AND NEW.status='PUBLISHED')
                 OR (OLD.status='PUBLISHED' AND NEW.status='RETIRED')) THEN
                RAISE EXCEPTION 'Invalid release transition';
            END IF;
            IF NOT EXISTS(SELECT 1 FROM catalog_release_seals s JOIN content_level_drafts d
                ON d.release_id=s.release_id WHERE s.release_id=OLD.id AND s.kind='MANAGED'
                AND d.closed_at IS NOT NULL) THEN
                RAISE EXCEPTION 'Managed release must be sealed and closed';
            END IF;
            IF NEW.status='PUBLISHED' AND NOT EXISTS(
                SELECT 1 FROM catalog_release_seals s
                JOIN LATERAL (SELECT status FROM release_distribution_decisions x
                    WHERE x.release_id=s.release_id AND x.content_digest=s.content_digest
                    ORDER BY decision_sequence DESC LIMIT 1) rights ON rights.status='CLEARED'
                WHERE s.release_id=OLD.id) THEN
                RAISE EXCEPTION 'Release distribution rights not cleared';
            END IF;
        END IF;
    END IF;
    RETURN NEW;
END;
$$;

-- Public projections fail closed for unknown legacy releases. The independently
-- authored local demo is the sole compatibility exception (metadata only).
CREATE VIEW visible_catalog_levels AS
SELECT r.id AS release_id,r.level_id,r.version,
    coalesce(s.name,l.name) AS name,coalesce(s.description,l.description) AS description,
    coalesce(s.sort_order,l.sort_order) AS sort_order,coalesce(s.curriculum_id,l.curriculum_id) AS curriculum_id
FROM catalog_releases r JOIN levels l ON l.id=r.level_id
JOIN curriculums c ON c.id=l.curriculum_id
LEFT JOIN published_level_snapshots s ON s.release_id=r.id
LEFT JOIN catalog_release_seals seal ON seal.release_id=r.id
WHERE r.status='PUBLISHED' AND NOT l.archived AND NOT c.archived AND (
    (seal.kind='MANAGED' AND s.release_id IS NOT NULL AND
        (SELECT status FROM release_distribution_decisions d WHERE d.release_id=r.id
            AND d.content_digest=seal.content_digest ORDER BY decision_sequence DESC LIMIT 1)='CLEARED')
    OR (r.id='00000000-0000-4000-8000-000000000050'::uuid AND
        r.level_id='00000000-0000-4000-8000-000000000002'::uuid AND r.version='demo-1'
        AND seal.release_id IS NULL AND NOT EXISTS(SELECT 1 FROM content_level_drafts d WHERE d.release_id=r.id))
);
CREATE VIEW visible_catalog_topics AS
SELECT v.release_id,v.level_id,t.topic_id AS id,t.name,t.sort_order
FROM visible_catalog_levels v JOIN published_topic_snapshots t ON t.release_id=v.release_id
UNION ALL
SELECT v.release_id,v.level_id,t.id,t.name,t.sort_order
FROM visible_catalog_levels v JOIN topics t ON t.level_id=v.level_id
WHERE v.release_id='00000000-0000-4000-8000-000000000050'::uuid
    AND EXISTS(SELECT 1 FROM release_word_topics m WHERE m.release_id=v.release_id AND m.topic_id=t.id)
    AND NOT EXISTS(SELECT 1 FROM catalog_release_seals s WHERE s.release_id=v.release_id);
CREATE VIEW visible_catalog_words AS
SELECT v.release_id,v.level_id,v.name AS level_name,v.sort_order AS level_order,
    w.word_id,w.revision_no,w.hanzi,w.pinyin,w.meaning_vi,w.meaning_en,
    w.search_hanzi,w.search_pinyin,w.search_meaning
FROM visible_catalog_levels v JOIN release_words rw ON rw.release_id=v.release_id
JOIN word_revisions w ON w.word_id=rw.word_id AND w.revision_no=rw.revision_no;
