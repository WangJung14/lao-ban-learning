CREATE TABLE characters (
 id uuid PRIMARY KEY, hanzi text NOT NULL UNIQUE CHECK(char_length(hanzi)=1)
);
CREATE TABLE character_revisions (
 character_id uuid NOT NULL REFERENCES characters(id), revision_no integer NOT NULL CHECK(revision_no>0),
 traditional text NOT NULL DEFAULT '', readings jsonb NOT NULL, stroke_count integer CHECK(stroke_count BETWEEN 1 AND 64),
 radical text NOT NULL DEFAULT '', meaning_vi text NOT NULL, notes text NOT NULL DEFAULT '',
 created_at timestamptz NOT NULL DEFAULT now(), created_by uuid NOT NULL REFERENCES identity_users(id),
 PRIMARY KEY(character_id,revision_no)
);
CREATE TABLE word_character_links (
 word_id uuid NOT NULL, revision_no integer NOT NULL, position integer NOT NULL CHECK(position>=0),
 character_id uuid NOT NULL, character_revision_no integer NOT NULL, reading text NOT NULL,
 PRIMARY KEY(word_id,revision_no,position),
 FOREIGN KEY(word_id,revision_no) REFERENCES word_revisions(word_id,revision_no),
 FOREIGN KEY(character_id,character_revision_no) REFERENCES character_revisions(character_id,revision_no)
);
CREATE TRIGGER character_revision_immutable BEFORE UPDATE OR DELETE ON character_revisions
 FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();
CREATE TRIGGER word_character_link_immutable BEFORE UPDATE OR DELETE ON word_character_links
 FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();
