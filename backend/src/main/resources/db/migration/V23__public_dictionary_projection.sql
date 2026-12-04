-- Shared public eligibility projection. Demo legacy is metadata-only.
CREATE VIEW visible_catalog_characters AS
SELECT v.release_id,v.level_id,v.version AS release_version,v.sort_order AS level_order,
    c.id AS character_id,c.hanzi,r.revision_no,r.traditional,r.readings,r.stroke_count,r.radical,r.meaning_vi,r.notes
FROM visible_catalog_levels v JOIN release_character_revisions p ON p.release_id=v.release_id
JOIN catalog_release_seals s ON s.release_id=v.release_id AND s.kind='MANAGED'
JOIN characters c ON c.id=p.character_id
JOIN character_revisions r ON r.character_id=p.character_id AND r.revision_no=p.character_revision_no;

CREATE VIEW visible_catalog_media AS
SELECT p.release_id,'WORD'::text AS entity_type,p.word_id AS entity_id,p.revision_no,m.asset_id,m.media_type,
    m.reading,m.locale,m.is_default,m.position,m.alt_text,NULL::varchar AS stroke_version
FROM visible_catalog_words p JOIN catalog_release_seals s ON s.release_id=p.release_id AND s.kind='MANAGED'
JOIN word_revision_media m ON m.word_id=p.word_id AND m.revision_no=p.revision_no
JOIN media_assets a ON a.id=m.asset_id AND a.status='READY' AND a.review_status='APPROVED' AND a.rights_status='CLEARED'
UNION ALL
SELECT p.release_id,'CHARACTER',p.character_id,p.revision_no,m.asset_id,m.media_type,
    m.reading,m.locale,m.is_default,NULL::integer,NULL::varchar,m.stroke_version
FROM visible_catalog_characters p JOIN character_revision_media m ON m.character_id=p.character_id AND m.revision_no=p.revision_no
JOIN media_assets a ON a.id=m.asset_id AND a.status='READY' AND a.review_status='APPROVED' AND a.rights_status='CLEARED';

-- Stable Han identity and example assembly are part of the immutable snapshot.
CREATE TRIGGER character_identity_immutable BEFORE UPDATE OR DELETE ON characters
    FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();
CREATE FUNCTION guard_word_example_insert() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE assembly xid8;
BEGIN
    SELECT media_assembly_xid INTO assembly FROM word_revisions
        WHERE word_id=NEW.word_id AND revision_no=NEW.revision_no;
    IF assembly IS DISTINCT FROM pg_current_xact_id() THEN
        RAISE EXCEPTION 'Word example revision is sealed or missing';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER word_example_insert_guard BEFORE INSERT ON word_revision_examples
    FOR EACH ROW EXECUTE FUNCTION guard_word_example_insert();
