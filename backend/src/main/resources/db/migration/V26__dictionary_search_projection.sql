-- V2 derived search index. Source revisions, release membership and seals stay immutable.
-- Built-in GIN array ops support literal Hanzi/Latin substring candidates without pg_trgm privileges.
CREATE FUNCTION dictionary_search_grams(value text) RETURNS text[]
LANGUAGE sql IMMUTABLE STRICT PARALLEL SAFE AS $$
    SELECT coalesce(array_agg(DISTINCT substr(value, i, n)), ARRAY[]::text[])
    FROM generate_series(1, char_length(value)) AS positions(i)
    CROSS JOIN generate_series(1, 3) AS lengths(n)
    WHERE i + n - 1 <= char_length(value)
$$;

CREATE TABLE dictionary_search_projections (
    release_id uuid NOT NULL REFERENCES catalog_releases(id),
    normalizer_version integer NOT NULL CHECK(normalizer_version=2),
    content_digest varchar(64) CHECK(content_digest ~ '^[0-9a-f]{64}$'),
    word_count bigint NOT NULL CHECK(word_count>=0),
    character_count bigint NOT NULL CHECK(character_count>=0),
    key_count bigint NOT NULL CHECK(key_count>=0),
    PRIMARY KEY(release_id,normalizer_version),
    CHECK(content_digest IS NOT NULL OR release_id='00000000-0000-4000-8000-000000000050'::uuid)
);
CREATE TABLE dictionary_search_keys (
    release_id uuid NOT NULL,
    normalizer_version integer NOT NULL CHECK(normalizer_version=2),
    entity_type varchar(9) NOT NULL CHECK(entity_type IN ('WORD','CHARACTER')),
    entity_id uuid NOT NULL,
    revision_no integer NOT NULL CHECK(revision_no>0),
    key_no integer NOT NULL CHECK(key_no>=0),
    channel varchar(20) NOT NULL CHECK(channel IN ('HANZI_SIMPLIFIED','HANZI_TRADITIONAL','PINYIN_PLAIN','PINYIN_TONE','VI')),
    key_value text NOT NULL CHECK(length(key_value)>0),
    grams text[] GENERATED ALWAYS AS (dictionary_search_grams(key_value)) STORED,
    PRIMARY KEY(release_id,normalizer_version,entity_type,entity_id,revision_no,key_no),
    FOREIGN KEY(release_id,normalizer_version)
        REFERENCES dictionary_search_projections(release_id,normalizer_version) DEFERRABLE INITIALLY DEFERRED
);
CREATE INDEX dictionary_search_grams_idx ON dictionary_search_keys USING gin(grams);
CREATE INDEX dictionary_search_scope_idx ON dictionary_search_keys(normalizer_version,channel,entity_type,release_id);

CREATE TRIGGER dictionary_search_key_immutable BEFORE UPDATE OR DELETE ON dictionary_search_keys
    FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();
CREATE TRIGGER dictionary_search_projection_immutable BEFORE UPDATE OR DELETE ON dictionary_search_projections
    FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();

-- Serialize additions with marker insertion. A committed projection is append-only per version.
CREATE FUNCTION guard_dictionary_search_key_insert() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    PERFORM 1 FROM catalog_releases WHERE id=NEW.release_id FOR UPDATE;
    IF EXISTS(SELECT 1 FROM dictionary_search_projections p
        WHERE p.release_id=NEW.release_id AND p.normalizer_version=NEW.normalizer_version) THEN
        RAISE EXCEPTION 'Dictionary search projection already finalized';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER dictionary_search_key_insert_guard BEFORE INSERT ON dictionary_search_keys
    FOR EACH ROW EXECUTE FUNCTION guard_dictionary_search_key_insert();

CREATE FUNCTION guard_dictionary_search_projection_insert() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    PERFORM 1 FROM catalog_releases WHERE id=NEW.release_id FOR UPDATE;
    IF NEW.content_digest IS NULL THEN
        IF NOT EXISTS(SELECT 1 FROM catalog_releases r WHERE r.id=NEW.release_id
            AND r.id='00000000-0000-4000-8000-000000000050'::uuid
            AND r.level_id='00000000-0000-4000-8000-000000000002'::uuid
            AND r.version='demo-1' AND r.status='PUBLISHED'
            AND NOT EXISTS(SELECT 1 FROM catalog_release_seals s WHERE s.release_id=r.id)) THEN
            RAISE EXCEPTION 'Unsealed dictionary projection is not allowed';
        END IF;
    ELSIF NOT EXISTS(SELECT 1 FROM catalog_release_seals s WHERE s.release_id=NEW.release_id
        AND s.kind='MANAGED' AND s.content_digest=NEW.content_digest
        AND s.word_count=NEW.word_count AND s.character_count=NEW.character_count) THEN
        RAISE EXCEPTION 'Dictionary projection does not match release seal';
    END IF;

    IF NEW.word_count<>(SELECT count(*) FROM release_words WHERE release_id=NEW.release_id)
       OR NEW.character_count<>(SELECT count(*) FROM release_character_revisions WHERE release_id=NEW.release_id)
       OR NEW.key_count<>(SELECT count(*) FROM dictionary_search_keys k
           WHERE k.release_id=NEW.release_id AND k.normalizer_version=NEW.normalizer_version)
       OR NEW.word_count<>(SELECT count(DISTINCT entity_id) FROM dictionary_search_keys k
           WHERE k.release_id=NEW.release_id AND k.normalizer_version=NEW.normalizer_version
           AND k.entity_type='WORD' AND k.channel='HANZI_SIMPLIFIED')
       OR NEW.character_count<>(SELECT count(DISTINCT entity_id) FROM dictionary_search_keys k
           WHERE k.release_id=NEW.release_id AND k.normalizer_version=NEW.normalizer_version
           AND k.entity_type='CHARACTER' AND k.channel='HANZI_SIMPLIFIED')
       OR EXISTS(SELECT 1 FROM dictionary_search_keys k
           WHERE k.release_id=NEW.release_id AND k.normalizer_version=NEW.normalizer_version
           AND ((k.entity_type='WORD' AND NOT EXISTS(SELECT 1 FROM release_words w
               WHERE w.release_id=k.release_id AND w.word_id=k.entity_id AND w.revision_no=k.revision_no))
             OR (k.entity_type='CHARACTER' AND NOT EXISTS(SELECT 1 FROM release_character_revisions c
               WHERE c.release_id=k.release_id AND c.character_id=k.entity_id AND c.character_revision_no=k.revision_no)))) THEN
        RAISE EXCEPTION 'Dictionary projection membership or key count mismatch';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER dictionary_search_projection_insert_guard BEFORE INSERT ON dictionary_search_projections
    FOR EACH ROW EXECUTE FUNCTION guard_dictionary_search_projection_insert();

-- No managed activation can make a release searchable without its completed V2 projection.
CREATE FUNCTION guard_dictionary_search_activation() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.status='PUBLISHED' AND OLD.status IS DISTINCT FROM NEW.status
       AND EXISTS(SELECT 1 FROM catalog_release_seals s WHERE s.release_id=NEW.id AND s.kind='MANAGED')
       AND NOT EXISTS(SELECT 1 FROM dictionary_search_projections p JOIN catalog_release_seals s
           ON s.release_id=p.release_id AND s.content_digest=p.content_digest
           WHERE p.release_id=NEW.id AND p.normalizer_version=2) THEN
        RAISE EXCEPTION 'Dictionary search projection is not ready';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER dictionary_search_activation_guard BEFORE UPDATE OF status ON catalog_releases
    FOR EACH ROW EXECUTE FUNCTION guard_dictionary_search_activation();
