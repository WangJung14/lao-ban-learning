ALTER TABLE curriculums ADD COLUMN code varchar(32);
ALTER TABLE curriculums ADD COLUMN description text NOT NULL DEFAULT '';
ALTER TABLE curriculums ADD COLUMN archived boolean NOT NULL DEFAULT false;
ALTER TABLE curriculums ADD COLUMN row_version bigint NOT NULL DEFAULT 1 CHECK(row_version>0);
ALTER TABLE curriculums ADD CONSTRAINT curriculum_code_format CHECK(code IS NULL OR code ~ '^[A-Z0-9_]{2,32}$');
CREATE UNIQUE INDEX curriculum_code_version_unique ON curriculums(code,version) WHERE code IS NOT NULL;
CREATE TABLE content_audit_logs (
 id uuid PRIMARY KEY, actor_id uuid NOT NULL REFERENCES identity_users(id),
 action varchar(64) NOT NULL, entity_type varchar(32) NOT NULL, entity_id uuid NOT NULL,
 before_data jsonb, after_data jsonb, reason varchar(500), created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX content_audit_created_idx ON content_audit_logs(created_at DESC,id);
