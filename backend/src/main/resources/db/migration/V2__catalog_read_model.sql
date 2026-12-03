-- Sprint 1 catalog read model. No admin writes or learner schema yet.
CREATE TABLE curriculums (
 id uuid PRIMARY KEY, name text NOT NULL, version text NOT NULL, UNIQUE(name,version)
);
CREATE TABLE levels (
 id uuid PRIMARY KEY, curriculum_id uuid NOT NULL REFERENCES curriculums(id),
 name text NOT NULL, description text NOT NULL, sort_order integer NOT NULL CHECK(sort_order >= 0),
 UNIQUE(curriculum_id,sort_order)
);
CREATE TABLE topics (
 id uuid PRIMARY KEY, level_id uuid NOT NULL REFERENCES levels(id), name text NOT NULL,
 sort_order integer NOT NULL CHECK(sort_order >= 0), UNIQUE(level_id,name), UNIQUE(id,level_id)
);
CREATE TABLE words (id uuid PRIMARY KEY);
CREATE TABLE word_revisions (
 word_id uuid NOT NULL REFERENCES words(id), revision_no integer NOT NULL CHECK(revision_no>0),
 hanzi text NOT NULL CHECK(length(trim(hanzi))>0), pinyin text NOT NULL CHECK(length(trim(pinyin))>0),
 meaning_vi text NOT NULL CHECK(length(trim(meaning_vi))>0), meaning_en text,
 search_hanzi text NOT NULL, search_pinyin text NOT NULL, search_meaning text NOT NULL,
 PRIMARY KEY(word_id,revision_no)
);
CREATE TABLE catalog_releases (
 id uuid PRIMARY KEY, level_id uuid NOT NULL REFERENCES levels(id), version text NOT NULL,
 status text NOT NULL CHECK(status IN ('DRAFT','PUBLISHED','RETIRED')),
 UNIQUE(level_id,version), UNIQUE(id,level_id)
);
CREATE UNIQUE INDEX one_published_catalog_per_level ON catalog_releases(level_id) WHERE status='PUBLISHED';
CREATE TABLE release_words (
 release_id uuid NOT NULL REFERENCES catalog_releases(id), word_id uuid NOT NULL,
 revision_no integer NOT NULL, PRIMARY KEY(release_id,word_id),
 FOREIGN KEY(word_id,revision_no) REFERENCES word_revisions(word_id,revision_no)
);
CREATE TABLE release_word_topics (
 release_id uuid NOT NULL, level_id uuid NOT NULL, word_id uuid NOT NULL, topic_id uuid NOT NULL,
 PRIMARY KEY(release_id,word_id,topic_id),
 FOREIGN KEY(release_id,word_id) REFERENCES release_words(release_id,word_id),
 FOREIGN KEY(release_id,level_id) REFERENCES catalog_releases(id,level_id),
 FOREIGN KEY(topic_id,level_id) REFERENCES topics(id,level_id)
);
CREATE INDEX release_words_word_idx ON release_words(word_id);
CREATE INDEX release_topics_topic_idx ON release_word_topics(topic_id,release_id);
CREATE VIEW published_catalog_words AS
 SELECT r.id AS release_id, r.level_id, l.name AS level_name, l.sort_order AS level_order,
        w.word_id, w.revision_no, w.hanzi,w.pinyin,w.meaning_vi,w.meaning_en,
        w.search_hanzi,w.search_pinyin,w.search_meaning
 FROM catalog_releases r JOIN levels l ON l.id=r.level_id
 JOIN release_words rw ON rw.release_id=r.id
 JOIN word_revisions w ON w.word_id=rw.word_id AND w.revision_no=rw.revision_no
 WHERE r.status='PUBLISHED';
