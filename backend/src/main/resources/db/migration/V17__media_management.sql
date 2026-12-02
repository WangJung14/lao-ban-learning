-- Metadata only. The storage adapter owns actual bytes and verification.
CREATE FUNCTION media_max_bytes(value text) RETURNS bigint
LANGUAGE sql IMMUTABLE STRICT AS $$
    SELECT CASE value
        WHEN 'MP3' THEN 2097152
        WHEN 'PNG' THEN 5242880
        WHEN 'JPEG' THEN 5242880
        WHEN 'WEBP' THEN 5242880
        WHEN 'HANZI_WRITER_JSON' THEN 524288
    END::bigint
$$;

CREATE TABLE media_objects (
    id uuid PRIMARY KEY,
    format varchar(24) NOT NULL CHECK (media_max_bytes(format) IS NOT NULL),
    sha256 varchar(64) NOT NULL CHECK (sha256 ~ '^[0-9a-f]{64}$'),
    size_bytes bigint NOT NULL CHECK (size_bytes BETWEEN 1 AND media_max_bytes(format)),
    storage_type varchar(12) NOT NULL DEFAULT 'LOCAL' CHECK (storage_type = 'LOCAL'),
    media_type varchar(12) GENERATED ALWAYS AS (
        CASE format WHEN 'MP3' THEN 'AUDIO'
                    WHEN 'HANZI_WRITER_JSON' THEN 'STROKE_DATA'
                    ELSE 'IMAGE' END
    ) STORED NOT NULL,
    storage_key text GENERATED ALWAYS AS (
        CASE format WHEN 'MP3' THEN 'audio/'
                    WHEN 'HANZI_WRITER_JSON' THEN 'strokes/'
                    ELSE 'images/' END
        || substring(sha256, 1, 2) || '/' || sha256 || '.'
        || CASE format WHEN 'MP3' THEN 'mp3' WHEN 'PNG' THEN 'png'
                       WHEN 'JPEG' THEN 'jpg' WHEN 'WEBP' THEN 'webp'
                       WHEN 'HANZI_WRITER_JSON' THEN 'json' END
    ) STORED NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (format, sha256),
    UNIQUE (storage_key),
    UNIQUE (id, media_type)
);

CREATE TRIGGER media_object_immutable BEFORE UPDATE OR DELETE ON media_objects
    FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();

CREATE TABLE media_assets (
    id uuid PRIMARY KEY,
    object_id uuid NOT NULL,
    media_type varchar(12) NOT NULL,
    source_type varchar(12) NOT NULL CHECK (source_type IN ('NATIVE','TTS','EXTERNAL','MANUAL')),
    provider varchar(100) NOT NULL CHECK (length(trim(provider)) > 0),
    source_reference text NOT NULL CHECK (length(trim(source_reference)) BETWEEN 1 AND 2000),
    license_reference text NOT NULL CHECK (length(trim(license_reference)) BETWEEN 1 AND 2000),
    provenance jsonb NOT NULL DEFAULT '{}' CHECK (jsonb_typeof(provenance) = 'object'),
    status varchar(10) NOT NULL DEFAULT 'READY' CHECK (status IN ('READY','ARCHIVED')),
    review_status varchar(16) NOT NULL DEFAULT 'PENDING_REVIEW'
        CHECK (review_status IN ('PENDING_REVIEW','APPROVED','REJECTED')),
    reviewed_by uuid REFERENCES identity_users(id),
    reviewed_at timestamptz,
    review_reason varchar(500),
    rights_status varchar(12) NOT NULL DEFAULT 'PENDING'
        CHECK (rights_status IN ('PENDING','CLEARED','RESTRICTED')),
    rights_by uuid REFERENCES identity_users(id),
    rights_at timestamptz,
    rights_reason varchar(500),
    created_by uuid NOT NULL REFERENCES identity_users(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    archived_by uuid REFERENCES identity_users(id),
    archived_at timestamptz,
    UNIQUE (id, media_type),
    FOREIGN KEY (object_id, media_type) REFERENCES media_objects(id, media_type),
    CHECK (media_type = 'AUDIO' OR source_type NOT IN ('NATIVE','TTS')),
    CHECK (
        (review_status = 'PENDING_REVIEW' AND reviewed_by IS NULL AND reviewed_at IS NULL AND review_reason IS NULL)
        OR (review_status IN ('APPROVED','REJECTED') AND reviewed_by IS NOT NULL
            AND reviewed_at IS NOT NULL AND reviewed_at >= created_at
            AND review_reason IS NOT NULL AND length(trim(review_reason)) > 0)
    ),
    CHECK (
        (rights_status = 'PENDING' AND rights_by IS NULL AND rights_at IS NULL AND rights_reason IS NULL)
        OR (rights_status IN ('CLEARED','RESTRICTED') AND rights_by IS NOT NULL
            AND rights_at IS NOT NULL AND rights_at >= created_at
            AND rights_reason IS NOT NULL AND length(trim(rights_reason)) > 0)
    ),
    CHECK (
        (status = 'READY' AND archived_by IS NULL AND archived_at IS NULL)
        OR (status = 'ARCHIVED' AND archived_by IS NOT NULL
            AND archived_at IS NOT NULL AND archived_at >= created_at)
    )
);
CREATE INDEX media_assets_object_idx ON media_assets(object_id);
CREATE INDEX media_assets_state_idx ON media_assets(status, review_status, rights_status, created_at, id);

CREATE FUNCTION guard_media_asset() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'Media assets cannot be deleted';
    END IF;
    IF TG_OP = 'INSERT' THEN
        IF NEW.status <> 'READY' OR NEW.review_status <> 'PENDING_REVIEW'
            OR NEW.rights_status <> 'PENDING' THEN
            RAISE EXCEPTION 'New media assets must start pending review and rights';
        END IF;
        RETURN NEW;
    END IF;
    IF ROW(NEW.id, NEW.object_id, NEW.media_type, NEW.source_type, NEW.provider,
           NEW.source_reference, NEW.license_reference, NEW.provenance, NEW.created_by, NEW.created_at)
        IS DISTINCT FROM
       ROW(OLD.id, OLD.object_id, OLD.media_type, OLD.source_type, OLD.provider,
           OLD.source_reference, OLD.license_reference, OLD.provenance, OLD.created_by, OLD.created_at) THEN
        RAISE EXCEPTION 'Media asset identity and provenance are immutable';
    END IF;
    IF OLD.status = 'ARCHIVED' AND NEW IS DISTINCT FROM OLD THEN
        RAISE EXCEPTION 'Archived media assets are immutable';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER media_asset_guard BEFORE INSERT OR UPDATE OR DELETE ON media_assets
    FOR EACH ROW EXECUTE FUNCTION guard_media_asset();

CREATE TABLE media_uploads (
    id uuid PRIMARY KEY,
    created_by uuid NOT NULL REFERENCES identity_users(id),
    idempotency_key uuid NOT NULL,
    declared_format varchar(24) NOT NULL CHECK (media_max_bytes(declared_format) IS NOT NULL),
    declared_sha256 varchar(64) NOT NULL CHECK (declared_sha256 ~ '^[0-9a-f]{64}$'),
    declared_size_bytes bigint NOT NULL CHECK (declared_size_bytes BETWEEN 1 AND media_max_bytes(declared_format)),
    status varchar(12) NOT NULL DEFAULT 'INITIATED'
        CHECK (status IN ('INITIATED','UPLOADED','COMPLETED','FAILED','EXPIRED')),
    created_at timestamptz NOT NULL DEFAULT now(),
    expires_at timestamptz NOT NULL CHECK (expires_at > created_at),
    uploaded_at timestamptz,
    terminal_at timestamptz,
    asset_id uuid REFERENCES media_assets(id),
    failure_code varchar(64),
    UNIQUE (created_by, idempotency_key),
    CHECK (uploaded_at IS NULL OR uploaded_at BETWEEN created_at AND expires_at),
    CHECK (terminal_at IS NULL OR terminal_at >= coalesce(uploaded_at, created_at)),
    CHECK (
        (status = 'INITIATED' AND uploaded_at IS NULL AND terminal_at IS NULL AND asset_id IS NULL AND failure_code IS NULL)
        OR (status = 'UPLOADED' AND uploaded_at IS NOT NULL AND terminal_at IS NULL AND asset_id IS NULL AND failure_code IS NULL)
        OR (status = 'COMPLETED' AND uploaded_at IS NOT NULL AND terminal_at IS NOT NULL
            AND terminal_at <= expires_at AND asset_id IS NOT NULL AND failure_code IS NULL)
        OR (status = 'FAILED' AND terminal_at IS NOT NULL AND asset_id IS NULL
            AND failure_code IS NOT NULL AND failure_code ~ '^[A-Z][A-Z0-9_]{0,63}$')
        OR (status = 'EXPIRED' AND terminal_at IS NOT NULL AND terminal_at >= expires_at
            AND asset_id IS NULL AND failure_code IS NULL)
    )
);
CREATE INDEX media_uploads_expiry_idx ON media_uploads(expires_at, id)
    WHERE status IN ('INITIATED','UPLOADED');
CREATE INDEX media_uploads_asset_idx ON media_uploads(asset_id) WHERE asset_id IS NOT NULL;

CREATE FUNCTION guard_media_upload() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'Media uploads cannot be deleted';
    END IF;
    IF TG_OP = 'INSERT' THEN
        IF NEW.status <> 'INITIATED' OR NEW.expires_at <= statement_timestamp() THEN
            RAISE EXCEPTION 'New uploads must be initiated and unexpired';
        END IF;
        RETURN NEW;
    END IF;
    IF ROW(NEW.id, NEW.created_by, NEW.idempotency_key, NEW.declared_format,
           NEW.declared_sha256, NEW.declared_size_bytes, NEW.created_at, NEW.expires_at)
        IS DISTINCT FROM
       ROW(OLD.id, OLD.created_by, OLD.idempotency_key, OLD.declared_format,
           OLD.declared_sha256, OLD.declared_size_bytes, OLD.created_at, OLD.expires_at) THEN
        RAISE EXCEPTION 'Upload declarations are immutable';
    END IF;
    IF NEW IS NOT DISTINCT FROM OLD THEN
        RETURN NEW;
    END IF;
    IF NOT ((OLD.status = 'INITIATED' AND NEW.status IN ('UPLOADED','FAILED','EXPIRED'))
        OR (OLD.status = 'UPLOADED' AND NEW.status IN ('COMPLETED','FAILED','EXPIRED'))) THEN
        RAISE EXCEPTION 'Invalid media upload transition';
    END IF;
    IF NEW.status IN ('UPLOADED','COMPLETED') AND NEW.expires_at <= statement_timestamp() THEN
        RAISE EXCEPTION 'Upload has expired';
    END IF;
    IF NEW.status = 'EXPIRED' AND NEW.expires_at > statement_timestamp() THEN
        RAISE EXCEPTION 'Upload is not expired';
    END IF;
    IF NEW.status <> 'UPLOADED' AND NEW.uploaded_at IS DISTINCT FROM OLD.uploaded_at THEN
        RAISE EXCEPTION 'Upload staging time is immutable';
    END IF;
    IF NEW.status = 'COMPLETED' THEN
        PERFORM 1 FROM media_assets a JOIN media_objects o ON o.id = a.object_id
            WHERE a.id = NEW.asset_id AND a.status = 'READY'
              AND o.format = NEW.declared_format AND o.sha256 = NEW.declared_sha256
              AND o.size_bytes = NEW.declared_size_bytes
            FOR SHARE OF a;
        IF NOT FOUND THEN
            RAISE EXCEPTION 'Finalized asset does not match upload declaration';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER media_upload_guard BEFORE INSERT OR UPDATE OR DELETE ON media_uploads
    FOR EACH ROW EXECUTE FUNCTION guard_media_upload();

-- Existing revisions remain sealed. Only the inserting transaction may assemble media.
ALTER TABLE word_revisions ADD COLUMN media_assembly_xid xid8;
ALTER TABLE character_revisions ADD COLUMN media_assembly_xid xid8;

CREATE FUNCTION mark_media_revision_assembly() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    NEW.media_assembly_xid := pg_current_xact_id();
    RETURN NEW;
END;
$$;
CREATE TRIGGER word_media_assembly_marker BEFORE INSERT ON word_revisions
    FOR EACH ROW EXECUTE FUNCTION mark_media_revision_assembly();
CREATE TRIGGER character_media_assembly_marker BEFORE INSERT ON character_revisions
    FOR EACH ROW EXECUTE FUNCTION mark_media_revision_assembly();

CREATE TABLE word_revision_media (
    id uuid PRIMARY KEY,
    word_id uuid NOT NULL,
    revision_no integer NOT NULL,
    asset_id uuid NOT NULL,
    media_type varchar(12) NOT NULL CHECK (media_type IN ('AUDIO','IMAGE')),
    reading varchar(300),
    locale varchar(35),
    is_default boolean NOT NULL DEFAULT false,
    position integer,
    alt_text varchar(500),
    FOREIGN KEY (word_id, revision_no) REFERENCES word_revisions(word_id, revision_no),
    FOREIGN KEY (asset_id, media_type) REFERENCES media_assets(id, media_type),
    UNIQUE (word_id, revision_no, asset_id),
    CHECK (
        (media_type = 'AUDIO' AND reading IS NOT NULL AND length(trim(reading)) > 0
            AND locale IS NOT NULL AND locale ~ '^[A-Za-z]{2,8}(-[A-Za-z0-9]{1,8})*$'
            AND position IS NULL AND alt_text IS NULL)
        OR (media_type = 'IMAGE' AND reading IS NULL AND locale IS NULL
            AND NOT is_default AND position IS NOT NULL AND position >= 0)
    )
);
CREATE UNIQUE INDEX word_media_default_audio_idx ON word_revision_media(word_id, revision_no)
    WHERE media_type = 'AUDIO' AND is_default;
CREATE UNIQUE INDEX word_media_image_position_idx ON word_revision_media(word_id, revision_no, position)
    WHERE media_type = 'IMAGE';
CREATE INDEX word_media_asset_idx ON word_revision_media(asset_id);

CREATE TABLE character_revision_media (
    id uuid PRIMARY KEY,
    character_id uuid NOT NULL,
    revision_no integer NOT NULL,
    asset_id uuid NOT NULL,
    media_type varchar(12) NOT NULL CHECK (media_type IN ('AUDIO','STROKE_DATA')),
    reading varchar(100),
    locale varchar(35),
    is_default boolean NOT NULL DEFAULT false,
    stroke_version varchar(100),
    FOREIGN KEY (character_id, revision_no) REFERENCES character_revisions(character_id, revision_no),
    FOREIGN KEY (asset_id, media_type) REFERENCES media_assets(id, media_type),
    CHECK (
        (media_type = 'AUDIO' AND reading IS NOT NULL AND length(trim(reading)) > 0
            AND locale IS NOT NULL AND locale ~ '^[A-Za-z]{2,8}(-[A-Za-z0-9]{1,8})*$'
            AND stroke_version IS NULL)
        OR (media_type = 'STROKE_DATA' AND reading IS NULL AND locale IS NULL
            AND NOT is_default AND stroke_version IS NOT NULL AND length(trim(stroke_version)) > 0)
    )
);
CREATE UNIQUE INDEX character_media_audio_asset_idx
    ON character_revision_media(character_id, revision_no, reading, asset_id) WHERE media_type = 'AUDIO';
CREATE UNIQUE INDEX character_media_default_audio_idx
    ON character_revision_media(character_id, revision_no, reading) WHERE media_type = 'AUDIO' AND is_default;
CREATE UNIQUE INDEX character_media_stroke_idx
    ON character_revision_media(character_id, revision_no) WHERE media_type = 'STROKE_DATA';
CREATE INDEX character_media_revision_idx ON character_revision_media(character_id, revision_no);
CREATE INDEX character_media_asset_idx ON character_revision_media(asset_id);

CREATE FUNCTION require_linkable_media(asset uuid, kind text) RETURNS void LANGUAGE plpgsql AS $$
BEGIN
    PERFORM 1 FROM media_assets
        WHERE id = asset AND media_type = kind AND status = 'READY'
          AND review_status = 'APPROVED' AND rights_status = 'CLEARED'
        FOR SHARE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Media asset is missing, incompatible or not approved for linking';
    END IF;
END;
$$;

CREATE FUNCTION guard_word_media_insert() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    assembly xid8;
    expected_reading text;
BEGIN
    SELECT media_assembly_xid, pinyin INTO assembly, expected_reading
        FROM word_revisions WHERE word_id = NEW.word_id AND revision_no = NEW.revision_no;
    IF assembly IS DISTINCT FROM pg_current_xact_id() THEN
        RAISE EXCEPTION 'Word revision is sealed or missing';
    END IF;
    IF NEW.media_type = 'AUDIO' AND NEW.reading IS DISTINCT FROM expected_reading THEN
        RAISE EXCEPTION 'Audio reading differs from word revision';
    END IF;
    PERFORM require_linkable_media(NEW.asset_id, NEW.media_type);
    RETURN NEW;
END;
$$;

CREATE FUNCTION guard_character_media_insert() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    assembly xid8;
    expected_readings jsonb;
BEGIN
    SELECT media_assembly_xid, readings INTO assembly, expected_readings
        FROM character_revisions WHERE character_id = NEW.character_id AND revision_no = NEW.revision_no;
    IF assembly IS DISTINCT FROM pg_current_xact_id() THEN
        RAISE EXCEPTION 'Character revision is sealed or missing';
    END IF;
    IF NEW.media_type = 'AUDIO' AND NOT EXISTS (
        SELECT 1 FROM jsonb_array_elements(expected_readings) AS item
            WHERE item->>'pinyin' = NEW.reading
    ) THEN
        RAISE EXCEPTION 'Audio reading is not in character revision';
    END IF;
    PERFORM require_linkable_media(NEW.asset_id, NEW.media_type);
    RETURN NEW;
END;
$$;
CREATE TRIGGER word_media_insert_guard BEFORE INSERT ON word_revision_media
    FOR EACH ROW EXECUTE FUNCTION guard_word_media_insert();
CREATE TRIGGER character_media_insert_guard BEFORE INSERT ON character_revision_media
    FOR EACH ROW EXECUTE FUNCTION guard_character_media_insert();
CREATE TRIGGER word_media_immutable BEFORE UPDATE OR DELETE ON word_revision_media
    FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();
CREATE TRIGGER character_media_immutable BEFORE UPDATE OR DELETE ON character_revision_media
    FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();
