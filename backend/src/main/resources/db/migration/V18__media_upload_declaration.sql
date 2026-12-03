-- Keep legacy V17 rows intact; never infer missing source/rights metadata.
ALTER TABLE media_uploads ADD COLUMN declaration jsonb;
ALTER TABLE media_uploads ADD CONSTRAINT media_upload_declaration_shape CHECK (
    declaration IS NULL OR (
        jsonb_typeof(declaration) = 'object'
        AND declaration ?& ARRAY['sourceType','provider','sourceReference','licenseReference','provenance']
        AND declaration - ARRAY['sourceType','provider','sourceReference','licenseReference','provenance'] = '{}'::jsonb
        AND jsonb_typeof(declaration->'sourceType') = 'string'
        AND declaration->>'sourceType' IN ('NATIVE','TTS','EXTERNAL','MANUAL')
        AND (declared_format = 'MP3' OR declaration->>'sourceType' NOT IN ('NATIVE','TTS'))
        AND jsonb_typeof(declaration->'provider') = 'string'
        AND length(trim(declaration->>'provider')) BETWEEN 1 AND 100
        AND jsonb_typeof(declaration->'sourceReference') = 'string'
        AND length(trim(declaration->>'sourceReference')) BETWEEN 1 AND 2000
        AND jsonb_typeof(declaration->'licenseReference') = 'string'
        AND length(trim(declaration->>'licenseReference')) BETWEEN 1 AND 2000
        AND jsonb_typeof(declaration->'provenance') = 'object'
        AND octet_length((declaration->'provenance')::text) <= 16384
    ) IS TRUE
);

CREATE FUNCTION guard_media_upload_declaration() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'INSERT' THEN
        IF NEW.declaration IS NULL THEN
            RAISE EXCEPTION 'Upload declaration is required';
        END IF;
        RETURN NEW;
    END IF;
    IF NEW.declaration IS DISTINCT FROM OLD.declaration THEN
        RAISE EXCEPTION 'Upload declaration is immutable';
    END IF;
    IF NEW.status IS DISTINCT FROM OLD.status AND NEW.status IN ('UPLOADED','COMPLETED') THEN
        IF NEW.declaration IS NULL THEN
            RAISE EXCEPTION 'Legacy upload cannot progress without original declaration';
        END IF;
        IF NEW.status = 'COMPLETED' THEN
            PERFORM 1 FROM media_assets a WHERE a.id = NEW.asset_id
                AND a.created_by = NEW.created_by
                AND jsonb_build_object(
                    'sourceType', a.source_type,
                    'provider', a.provider,
                    'sourceReference', a.source_reference,
                    'licenseReference', a.license_reference,
                    'provenance', a.provenance
                ) = NEW.declaration
                FOR SHARE;
            IF NOT FOUND THEN
                RAISE EXCEPTION 'Finalized asset provenance differs from upload declaration';
            END IF;
        END IF;
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER media_upload_metadata_guard BEFORE INSERT OR UPDATE ON media_uploads
    FOR EACH ROW EXECUTE FUNCTION guard_media_upload_declaration();

ALTER TABLE media_assets ADD COLUMN row_version bigint NOT NULL DEFAULT 1 CHECK (row_version > 0);

CREATE FUNCTION guard_media_asset_version() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'INSERT' THEN
        IF NEW.row_version <> 1 THEN
            RAISE EXCEPTION 'New asset version must be 1';
        END IF;
        RETURN NEW;
    END IF;
    IF NEW.row_version IS DISTINCT FROM OLD.row_version THEN
        RAISE EXCEPTION 'Asset version is database managed';
    END IF;
    IF NEW IS DISTINCT FROM OLD THEN
        NEW.row_version := OLD.row_version + 1;
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER media_asset_version_guard BEFORE INSERT OR UPDATE ON media_assets
    FOR EACH ROW EXECUTE FUNCTION guard_media_asset_version();
