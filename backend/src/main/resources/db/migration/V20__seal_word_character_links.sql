-- V17 already marks new word revisions with the creating top-level transaction.
-- Historical rows (including pre-V17 NULL markers) remain readable and sealed.
CREATE FUNCTION guard_word_character_link_insert() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    assembly xid8;
    word_hanzi text;
    target_hanzi text;
    target_readings jsonb;
BEGIN
    SELECT media_assembly_xid, hanzi INTO assembly, word_hanzi
        FROM word_revisions WHERE word_id = NEW.word_id AND revision_no = NEW.revision_no;
    IF assembly IS DISTINCT FROM pg_current_xact_id() THEN
        RAISE EXCEPTION 'Word character revision is sealed or missing';
    END IF;
    SELECT c.hanzi, r.readings INTO target_hanzi, target_readings
        FROM character_revisions r JOIN characters c ON c.id = r.character_id
        WHERE r.character_id = NEW.character_id AND r.revision_no = NEW.character_revision_no;
    IF NEW.position >= char_length(word_hanzi) OR NEW.position < 0
        OR substring(word_hanzi FROM NEW.position + 1 FOR 1) IS DISTINCT FROM target_hanzi
        OR NOT EXISTS (SELECT 1 FROM jsonb_array_elements(target_readings) AS item
                       WHERE item->>'pinyin' = NEW.reading) THEN
        RAISE EXCEPTION 'Character identity, position or reading differs from pinned revision';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER word_character_link_insert_guard BEFORE INSERT ON word_character_links
    FOR EACH ROW EXECUTE FUNCTION guard_word_character_link_insert();
