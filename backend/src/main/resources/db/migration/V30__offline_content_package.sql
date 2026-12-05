-- 08B local/test runtime. Separate offline decisions from stream clearance.
CREATE TABLE offline_media_decisions (
    id uuid PRIMARY KEY,
    asset_id uuid NOT NULL REFERENCES media_assets(id),
    asset_row_version bigint NOT NULL CHECK(asset_row_version>0),
    allowed boolean NOT NULL,
    evidence_reference text NOT NULL CHECK(length(btrim(evidence_reference)) BETWEEN 1 AND 2000),
    actor_id uuid NOT NULL REFERENCES identity_users(id),
    decided_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    decision_sequence bigint GENERATED ALWAYS AS IDENTITY UNIQUE
);
CREATE INDEX offline_media_decision_latest ON offline_media_decisions(asset_id,decision_sequence DESC);
CREATE TRIGGER offline_media_decision_immutable BEFORE UPDATE OR DELETE ON offline_media_decisions
    FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();

-- Every pinned association, including assets that later become ineligible.
CREATE VIEW offline_release_media AS
SELECT p.release_id,'WORD'::text AS entity_type,p.word_id AS entity_id,p.revision_no,
    m.id AS association_id,m.asset_id,m.media_type,m.reading,m.locale,m.is_default,m.position,m.alt_text,
    NULL::varchar AS stroke_version
FROM release_words p JOIN word_revision_media m ON m.word_id=p.word_id AND m.revision_no=p.revision_no
UNION ALL
SELECT p.release_id,'CHARACTER',p.character_id,p.character_revision_no,
    m.id,m.asset_id,m.media_type,m.reading,m.locale,m.is_default,NULL::integer,NULL::varchar,m.stroke_version
FROM release_character_revisions p JOIN character_revision_media m
 ON m.character_id=p.character_id AND m.revision_no=p.character_revision_no;

CREATE VIEW offline_release_eligible AS
SELECT v.release_id,v.level_id,v.version,s.content_digest,s.word_count,s.character_count,s.link_count,
    d.id AS text_decision_id
FROM visible_catalog_levels v JOIN catalog_release_seals s ON s.release_id=v.release_id AND s.kind='MANAGED'
JOIN LATERAL (SELECT x.id,x.status,x.offline_allowed FROM release_distribution_decisions x
 WHERE x.release_id=v.release_id AND x.content_digest=s.content_digest
 ORDER BY x.decision_sequence DESC LIMIT 1) d ON d.status='CLEARED' AND d.offline_allowed;

CREATE VIEW offline_release_asset_policy AS
SELECT DISTINCT m.release_id,a.id AS asset_id,a.row_version,o.format,o.sha256,o.size_bytes,
    d.id AS decision_id,
    coalesce(a.status='READY' AND a.review_status='APPROVED' AND a.rights_status='CLEARED'
        AND d.allowed AND d.asset_row_version=a.row_version,false) AS allowed
FROM offline_release_media m JOIN media_assets a ON a.id=m.asset_id
JOIN media_objects o ON o.id=a.object_id
LEFT JOIN LATERAL (SELECT x.id,x.allowed,x.asset_row_version FROM offline_media_decisions x
 WHERE x.asset_id=a.id ORDER BY x.decision_sequence DESC LIMIT 1) d ON true;

-- Small, atomic local/test artifact store. Production object storage is a separate release gate.
CREATE TABLE offline_content_packages (
    id uuid PRIMARY KEY,
    release_id uuid NOT NULL REFERENCES catalog_releases(id),
    rights_digest varchar(64) NOT NULL CHECK(rights_digest ~ '^[a-f0-9]{64}$'),
    content_digest varchar(64) NOT NULL CHECK(content_digest ~ '^[a-f0-9]{64}$'),
    created_at timestamptz NOT NULL,
    archive_sha256 varchar(64) NOT NULL CHECK(archive_sha256 ~ '^[a-f0-9]{64}$'),
    archive_size bigint NOT NULL CHECK(archive_size BETWEEN 1 AND 33554432),
    manifest jsonb NOT NULL CHECK(jsonb_typeof(manifest)='object'),
    archive bytea NOT NULL CHECK(octet_length(archive)=archive_size),
    UNIQUE(release_id,rights_digest)
);
CREATE TRIGGER offline_content_package_immutable BEFORE UPDATE ON offline_content_packages
    FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();
