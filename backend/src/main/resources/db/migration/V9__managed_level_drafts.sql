ALTER TABLE levels ADD COLUMN code varchar(32);
ALTER TABLE levels ADD COLUMN archived boolean NOT NULL DEFAULT false;
CREATE UNIQUE INDEX level_code_unique ON levels(curriculum_id,code) WHERE code IS NOT NULL;
CREATE TABLE content_level_drafts (
 release_id uuid PRIMARY KEY, level_id uuid NOT NULL UNIQUE,
 name text NOT NULL, description text NOT NULL, sort_order integer NOT NULL CHECK(sort_order>=0),
 target_vocabulary_count integer CHECK(target_vocabulary_count>=0),
 row_version bigint NOT NULL DEFAULT 1 CHECK(row_version>0),
 FOREIGN KEY(release_id,level_id) REFERENCES catalog_releases(id,level_id)
);
-- Draft-only topic metadata. Existing published topic rows are not edited.
CREATE TABLE content_topic_drafts (
 release_id uuid NOT NULL, level_id uuid NOT NULL, topic_id uuid NOT NULL,
 code varchar(32), name text NOT NULL, name_zh text NOT NULL DEFAULT '',
 description text NOT NULL DEFAULT '', sort_order integer NOT NULL CHECK(sort_order>=0),
 archived boolean NOT NULL DEFAULT false, row_version bigint NOT NULL DEFAULT 1 CHECK(row_version>0),
 PRIMARY KEY(release_id,topic_id),
 FOREIGN KEY(release_id,level_id) REFERENCES catalog_releases(id,level_id),
 FOREIGN KEY(topic_id,level_id) REFERENCES topics(id,level_id)
);
CREATE UNIQUE INDEX content_topic_code_unique ON content_topic_drafts(release_id,code) WHERE code IS NOT NULL;
CREATE UNIQUE INDEX content_topic_name_unique ON content_topic_drafts(release_id,lower(name)) WHERE NOT archived;
