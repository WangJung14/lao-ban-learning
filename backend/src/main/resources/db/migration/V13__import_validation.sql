ALTER TABLE content_import_jobs ADD COLUMN warning_items integer NOT NULL DEFAULT 0 CHECK(warning_items>=0);
ALTER TABLE content_import_items ADD COLUMN warnings jsonb NOT NULL DEFAULT '[]';
