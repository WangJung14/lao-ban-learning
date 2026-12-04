-- Allow explicit version labels on unsealed managed drafts only.
CREATE OR REPLACE FUNCTION guard_managed_release_activation() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF EXISTS(SELECT 1 FROM catalog_release_seals WHERE release_id=OLD.id)
       OR EXISTS(SELECT 1 FROM content_level_drafts WHERE release_id=OLD.id) THEN
        IF NEW.id IS DISTINCT FROM OLD.id OR NEW.level_id IS DISTINCT FROM OLD.level_id THEN
            RAISE EXCEPTION 'Release identity is immutable';
        END IF;
        IF NEW.version IS DISTINCT FROM OLD.version AND NOT (
            OLD.status='DRAFT' AND NEW.status='DRAFT'
            AND NOT EXISTS(SELECT 1 FROM catalog_release_seals WHERE release_id=OLD.id)
            AND EXISTS(SELECT 1 FROM content_level_drafts WHERE release_id=OLD.id AND closed_at IS NULL)
            AND NEW.version ~ '^[A-Za-z0-9][A-Za-z0-9._-]{0,79}
            IF NOT ((OLD.status IN ('DRAFT','RETIRED') AND NEW.status='PUBLISHED')
                 OR (OLD.status='PUBLISHED' AND NEW.status='RETIRED')) THEN
                RAISE EXCEPTION 'Invalid release transition';
            END IF;
            IF NOT EXISTS(SELECT 1 FROM catalog_release_seals s JOIN content_level_drafts d
                ON d.release_id=s.release_id WHERE s.release_id=OLD.id AND s.kind='MANAGED'
                AND d.closed_at IS NOT NULL) THEN
                RAISE EXCEPTION 'Managed release must be sealed and closed';
            END IF;
            IF NEW.status='PUBLISHED' AND NOT EXISTS(
                SELECT 1 FROM catalog_release_seals s
                JOIN LATERAL (SELECT status FROM release_distribution_decisions x
                    WHERE x.release_id=s.release_id AND x.content_digest=s.content_digest
                    ORDER BY decision_sequence DESC LIMIT 1) rights ON rights.status='CLEARED'
                WHERE s.release_id=OLD.id) THEN
                RAISE EXCEPTION 'Release distribution rights not cleared';
            END IF;
        END IF;
    END IF;
    RETURN NEW;
END;
$$;

 AND NEW.version NOT LIKE 'draft-%'
        ) THEN RAISE EXCEPTION 'Release version is immutable or invalid'; END IF;
        IF NEW.status IS DISTINCT FROM OLD.status THEN
            IF NOT ((OLD.status IN ('DRAFT','RETIRED') AND NEW.status='PUBLISHED')
                 OR (OLD.status='PUBLISHED' AND NEW.status='RETIRED')) THEN
                RAISE EXCEPTION 'Invalid release transition';
            END IF;
            IF NOT EXISTS(SELECT 1 FROM catalog_release_seals s JOIN content_level_drafts d
                ON d.release_id=s.release_id WHERE s.release_id=OLD.id AND s.kind='MANAGED'
                AND d.closed_at IS NOT NULL) THEN
                RAISE EXCEPTION 'Managed release must be sealed and closed';
            END IF;
            IF NEW.status='PUBLISHED' AND NOT EXISTS(
                SELECT 1 FROM catalog_release_seals s
                JOIN LATERAL (SELECT status FROM release_distribution_decisions x
                    WHERE x.release_id=s.release_id AND x.content_digest=s.content_digest
                    ORDER BY decision_sequence DESC LIMIT 1) rights ON rights.status='CLEARED'
                WHERE s.release_id=OLD.id) THEN
                RAISE EXCEPTION 'Release distribution rights not cleared';
            END IF;
        END IF;
    END IF;
    RETURN NEW;
END;
$$;

