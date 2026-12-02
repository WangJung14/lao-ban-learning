-- Imported source identity is independent of level and mutable vocabulary content.
CREATE TABLE word_source_mappings (
    source_name varchar(150) COLLATE "C" NOT NULL CHECK (length(trim(source_name)) > 0),
    source_id varchar(128) COLLATE "C" NOT NULL CHECK (source_id ~ '^[A-Za-z0-9][A-Za-z0-9._:-]{0,127}$'),
    word_id uuid NOT NULL,
    revision_no integer NOT NULL,
    import_job_id uuid NOT NULL,
    row_number integer NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (source_name, source_id),
    UNIQUE (import_job_id, row_number),
    FOREIGN KEY (word_id, revision_no) REFERENCES word_revisions(word_id, revision_no),
    FOREIGN KEY (import_job_id, row_number) REFERENCES content_import_items(job_id, row_number)
);
CREATE INDEX word_source_mappings_word_idx ON word_source_mappings(word_id);
CREATE TRIGGER word_source_mapping_immutable BEFORE UPDATE OR DELETE ON word_source_mappings
    FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();
