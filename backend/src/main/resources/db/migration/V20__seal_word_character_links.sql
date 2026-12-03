-- Reuse the transaction marker installed in V17; preserve historical links,
-- including legacy readings that predate canonicalization. No historical rewrite.
CREATE FUNCTION guard_word_character_link_insert() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    assembly xid8;
BEGIN
    SELECT media_assembly_xid INTO assembly
        FROM word_revisions WHERE word_id = NEW.word_id AND revision_no = NEW.revision_no;
    IF assembly IS DISTINCT FROM pg_current_xact_id() THEN
        RAISE EXCEPTION 'Word character revision is sealed or missing';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER word_character_link_insert_guard BEFORE INSERT ON word_character_links
    FOR EACH ROW EXECUTE FUNCTION guard_word_character_link_insert();
