-- Rights metadata is informational unless an explicit restriction exists.
-- Preserve V17/V18 checksums and existing review/audit history.
CREATE OR REPLACE FUNCTION require_linkable_media(asset uuid, kind text) RETURNS void LANGUAGE plpgsql AS $$
BEGIN
    PERFORM 1 FROM media_assets
        WHERE id = asset AND media_type = kind AND status = 'READY'
          AND review_status = 'APPROVED' AND rights_status <> 'RESTRICTED'
        FOR SHARE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Media asset is missing, incompatible or not approved for linking';
    END IF;
END;
$$;
