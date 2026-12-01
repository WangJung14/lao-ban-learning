ALTER TABLE word_revisions ADD COLUMN traditional text;
ALTER TABLE word_revisions ADD COLUMN notes text NOT NULL DEFAULT '';
ALTER TABLE word_revisions ADD COLUMN part_of_speech text[] NOT NULL DEFAULT '{}';
ALTER TABLE word_revisions ADD COLUMN created_at timestamptz NOT NULL DEFAULT now();
ALTER TABLE word_revisions ADD COLUMN created_by uuid REFERENCES identity_users(id);
CREATE TABLE word_revision_examples (
 word_id uuid NOT NULL, revision_no integer NOT NULL, position integer NOT NULL CHECK(position>=0),
 hanzi text NOT NULL, pinyin text NOT NULL, meaning_vi text NOT NULL, meaning_en text,
 PRIMARY KEY(word_id,revision_no,position),
 FOREIGN KEY(word_id,revision_no) REFERENCES word_revisions(word_id,revision_no)
);
CREATE FUNCTION reject_content_revision_mutation() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'Content revisions are append-only'; END;
$$;
CREATE TRIGGER word_revision_immutable BEFORE UPDATE OR DELETE ON word_revisions
 FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();
CREATE TRIGGER word_example_immutable BEFORE UPDATE OR DELETE ON word_revision_examples
 FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();
