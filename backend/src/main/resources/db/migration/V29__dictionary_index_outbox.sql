-- Durable outbox for immutable managed search generations. No external calls in publication.
CREATE TABLE dictionary_index_outbox (
    release_id uuid PRIMARY KEY REFERENCES catalog_releases(id),
    content_digest varchar(64) NOT NULL CHECK(content_digest ~ '^[0-9a-f]{64}$'),
    state varchar(10) NOT NULL DEFAULT 'PENDING' CHECK(state IN ('PENDING','RUNNING','READY','DEAD')),
    attempts integer NOT NULL DEFAULT 0 CHECK(attempts BETWEEN 0 AND 5),
    available_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    lease_token uuid,
    lease_until timestamptz,
    index_name text,
    document_count bigint CHECK(document_count>=0),
    manifest_sha256 varchar(64) CHECK(manifest_sha256 ~ '^[0-9a-f]{64}$'),
    last_error varchar(80),
    CHECK ((state='RUNNING')=(lease_token IS NOT NULL AND lease_until IS NOT NULL)),
    CHECK ((state='READY')=(index_name IS NOT NULL AND document_count IS NOT NULL AND manifest_sha256 IS NOT NULL)),
    CHECK (state='RUNNING' OR (lease_token IS NULL AND lease_until IS NULL)),
    CHECK (state='READY' OR (index_name IS NULL AND document_count IS NULL AND manifest_sha256 IS NULL))
);
CREATE INDEX dictionary_index_outbox_poll ON dictionary_index_outbox(state,available_at,lease_until);

CREATE FUNCTION enqueue_dictionary_index() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.status='PUBLISHED' AND OLD.status IS DISTINCT FROM NEW.status THEN
        INSERT INTO dictionary_index_outbox(release_id,content_digest)
        SELECT p.release_id,p.content_digest FROM dictionary_search_projections p
        JOIN catalog_release_seals s ON s.release_id=p.release_id AND s.content_digest=p.content_digest
        WHERE p.release_id=NEW.id AND p.normalizer_version=2 AND s.kind='MANAGED'
        ON CONFLICT (release_id) DO NOTHING;
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER dictionary_index_enqueue AFTER UPDATE OF status ON catalog_releases
    FOR EACH ROW EXECUTE FUNCTION enqueue_dictionary_index();

-- Existing active managed snapshots; rollback activation enqueues retired ones when needed.
INSERT INTO dictionary_index_outbox(release_id,content_digest)
SELECT p.release_id,p.content_digest FROM dictionary_search_projections p
JOIN catalog_release_seals s ON s.release_id=p.release_id AND s.content_digest=p.content_digest
JOIN catalog_releases r ON r.id=p.release_id
WHERE p.normalizer_version=2 AND s.kind='MANAGED' AND r.status='PUBLISHED'
ON CONFLICT (release_id) DO NOTHING;

-- Operator replay is explicit; old attempts can never complete the new lease.
CREATE FUNCTION replay_dictionary_index(target uuid) RETURNS boolean LANGUAGE plpgsql AS $$
BEGIN
    UPDATE dictionary_index_outbox SET state='PENDING',attempts=0,available_at=clock_timestamp(),last_error=NULL
    WHERE release_id=target AND state='DEAD';
    RETURN FOUND;
END;
$$;

-- Explicit rebuild after operator verifies missing/corrupt index. Readiness is withdrawn first.
-- Old generation remains quarantined; cleanup is separate from transaction/uncertain commit.
CREATE FUNCTION rebuild_dictionary_index(target uuid) RETURNS boolean LANGUAGE plpgsql AS $$
BEGIN
    UPDATE dictionary_index_outbox SET state='PENDING',attempts=0,available_at=clock_timestamp(),
        last_error=NULL,index_name=NULL,document_count=NULL,manifest_sha256=NULL
    WHERE release_id=target AND state='READY';
    RETURN FOUND;
END;
$$;
