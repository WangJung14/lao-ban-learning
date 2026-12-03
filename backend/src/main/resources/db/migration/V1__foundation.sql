-- Technical baseline only; domain migrations require review.
CREATE TABLE foundation_metadata (
    id integer PRIMARY KEY CHECK (id = 1),
    schema_label varchar(64) NOT NULL
);
INSERT INTO foundation_metadata (id, schema_label) VALUES (1, 'sprint-0');
