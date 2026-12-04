-- Preserve release history and close managed drafts only after a valid seal exists.
-- Existing historical closed drafts from V21 are not rewritten.
CREATE TRIGGER catalog_release_delete_guard BEFORE DELETE ON catalog_releases
    FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();

CREATE OR REPLACE FUNCTION guard_managed_draft_history() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP='DELETE' THEN RAISE EXCEPTION 'Managed draft history cannot be deleted'; END IF;
    IF OLD.release_id IS DISTINCT FROM NEW.release_id OR OLD.level_id IS DISTINCT FROM NEW.level_id
       OR OLD.closed_at IS NOT NULL THEN
        RAISE EXCEPTION 'Managed draft history is immutable';
    END IF;
    IF NEW.closed_at IS NOT NULL AND NOT EXISTS (
        SELECT 1 FROM catalog_release_seals
        WHERE release_id=OLD.release_id AND kind='MANAGED'
    ) THEN
        RAISE EXCEPTION 'Managed draft must be sealed before closing';
    END IF;
    RETURN NEW;
END;
$$;
