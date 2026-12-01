CREATE TABLE content_import_jobs (
 id uuid PRIMARY KEY, actor_id uuid NOT NULL REFERENCES identity_users(id),
 idempotency_key uuid NOT NULL, payload_hash varchar(64) NOT NULL,
 draft_id uuid NOT NULL REFERENCES content_level_drafts(release_id),
 schema_version varchar(20) NOT NULL, mode varchar(30) NOT NULL CHECK(mode='CREATE_ONLY'),
 source_name varchar(150) NOT NULL, license_reference varchar(500) NOT NULL,
 status varchar(30) NOT NULL CHECK(status IN ('RECEIVED','VALIDATION_FAILED','VALIDATED','QUEUED','PROCESSING','COMPLETED','FAILED','CANCELLED')),
 total_items integer NOT NULL CHECK(total_items BETWEEN 1 AND 1000),
 valid_items integer NOT NULL DEFAULT 0, invalid_items integer NOT NULL DEFAULT 0,
 committed_items integer NOT NULL DEFAULT 0, validated_draft_version bigint,
 attempt integer NOT NULL DEFAULT 0, last_error varchar(200),
 created_at timestamptz NOT NULL DEFAULT now(), started_at timestamptz, completed_at timestamptz,
 claim_id uuid, lease_until timestamptz,
 UNIQUE(actor_id,idempotency_key)
);
CREATE INDEX content_import_queue ON content_import_jobs(status,created_at,id);
CREATE TABLE content_import_items (
 job_id uuid NOT NULL REFERENCES content_import_jobs(id), row_number integer NOT NULL CHECK(row_number>0),
 raw_data jsonb NOT NULL, errors jsonb NOT NULL DEFAULT '[]',
 PRIMARY KEY(job_id,row_number)
);
