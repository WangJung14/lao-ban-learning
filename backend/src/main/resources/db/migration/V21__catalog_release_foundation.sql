-- Task 08.02A: additive release foundation; no managed publication enabled yet.
-- Preserve historical import-job FKs; only one editable managed draft per level.
ALTER TABLE content_level_drafts ADD COLUMN closed_at timestamptz;
UPDATE content_level_drafts d SET closed_at=statement_timestamp()
FROM catalog_releases r WHERE r.id=d.release_id AND r.status<>'DRAFT';
ALTER TABLE content_level_drafts DROP CONSTRAINT content_level_drafts_level_id_key;
CREATE UNIQUE INDEX content_one_open_draft_per_level ON content_level_drafts(level_id)
    WHERE closed_at IS NULL;

CREATE TABLE published_level_snapshots (
    release_id uuid PRIMARY KEY,
    level_id uuid NOT NULL,
    curriculum_id uuid NOT NULL REFERENCES curriculums(id),
    code varchar(32),
    name text NOT NULL CHECK(length(btrim(name))>0),
    description text NOT NULL,
    sort_order integer NOT NULL CHECK(sort_order>=0),
    target_vocabulary_count integer CHECK(target_vocabulary_count>=0),
    FOREIGN KEY(release_id,level_id) REFERENCES catalog_releases(id,level_id)
);
CREATE TABLE published_topic_snapshots (
    release_id uuid NOT NULL,
    level_id uuid NOT NULL,
    topic_id uuid NOT NULL,
    code varchar(32),
    name text NOT NULL CHECK(length(btrim(name))>0),
    name_zh text NOT NULL,
    description text NOT NULL,
    sort_order integer NOT NULL CHECK(sort_order>=0),
    PRIMARY KEY(release_id,topic_id),
    FOREIGN KEY(release_id,level_id) REFERENCES catalog_releases(id,level_id),
    FOREIGN KEY(topic_id,level_id) REFERENCES topics(id,level_id)
);
CREATE TABLE release_character_revisions (
    release_id uuid NOT NULL REFERENCES catalog_releases(id),
    character_id uuid NOT NULL,
    character_revision_no integer NOT NULL,
    PRIMARY KEY(release_id,character_id),
    FOREIGN KEY(character_id,character_revision_no) REFERENCES character_revisions(character_id,revision_no)
);
CREATE INDEX release_character_reverse_idx ON release_character_revisions(character_id,character_revision_no,release_id);
CREATE INDEX word_character_reverse_idx ON word_character_links(character_id,character_revision_no,word_id,revision_no);

CREATE TABLE catalog_release_seals (
    release_id uuid PRIMARY KEY REFERENCES catalog_releases(id),
    schema_version integer NOT NULL CHECK(schema_version>0),
    content_digest varchar(64) NOT NULL CHECK(content_digest ~ '^[0-9a-f]{64}$'),
    policy_version integer NOT NULL CHECK(policy_version>0),
    kind varchar(10) NOT NULL CHECK(kind IN ('MANAGED','LEGACY')),
    sealed_at timestamptz NOT NULL DEFAULT now(),
    sealed_by uuid REFERENCES identity_users(id),
    word_count bigint NOT NULL CHECK(word_count>=0),
    character_count bigint NOT NULL CHECK(character_count>=0),
    link_count bigint NOT NULL CHECK(link_count>=0),
    CHECK(kind='LEGACY' OR sealed_by IS NOT NULL)
);
CREATE TRIGGER catalog_release_seal_immutable BEFORE UPDATE OR DELETE ON catalog_release_seals
    FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();

CREATE TABLE release_distribution_decisions (
    id uuid PRIMARY KEY,
    release_id uuid NOT NULL REFERENCES catalog_releases(id),
    content_digest varchar(64) NOT NULL CHECK(content_digest ~ '^[0-9a-f]{64}$'),
    status varchar(10) NOT NULL CHECK(status IN ('CLEARED','RESTRICTED')),
    offline_allowed boolean NOT NULL DEFAULT false,
    evidence_reference text NOT NULL CHECK(length(btrim(evidence_reference)) BETWEEN 1 AND 2000),
    reason varchar(500) NOT NULL CHECK(length(btrim(reason))>0),
    actor_id uuid NOT NULL REFERENCES identity_users(id),
    decided_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    decision_sequence bigint GENERATED ALWAYS AS IDENTITY UNIQUE,
    CHECK(status='CLEARED' OR NOT offline_allowed)
);
CREATE INDEX release_distribution_latest_idx
    ON release_distribution_decisions(release_id,content_digest,decision_sequence DESC);
CREATE TRIGGER release_distribution_immutable BEFORE UPDATE OR DELETE ON release_distribution_decisions
    FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();

-- Serialize membership changes with sealing, including direct SQL. Legacy unsealed
-- rows deliberately retain V2 behavior until the dedicated compatibility slice.
CREATE FUNCTION guard_release_member() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE target uuid;
BEGIN
    IF TG_OP='UPDATE' AND OLD.release_id IS DISTINCT FROM NEW.release_id THEN
        RAISE EXCEPTION 'Release membership cannot move between releases';
    END IF;
    IF TG_OP='DELETE' THEN target:=OLD.release_id; ELSE target:=NEW.release_id; END IF;
    PERFORM 1 FROM catalog_releases WHERE id=target FOR UPDATE;
    IF EXISTS(SELECT 1 FROM catalog_release_seals WHERE release_id=target)
       OR EXISTS(SELECT 1 FROM content_level_drafts WHERE release_id=target AND closed_at IS NOT NULL) THEN
        RAISE EXCEPTION 'Release is sealed or closed';
    END IF;
    IF TG_OP='DELETE' THEN RETURN OLD; END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER release_words_seal_guard BEFORE INSERT OR UPDATE OR DELETE ON release_words
    FOR EACH ROW EXECUTE FUNCTION guard_release_member();
CREATE TRIGGER release_topics_seal_guard BEFORE INSERT OR UPDATE OR DELETE ON release_word_topics
    FOR EACH ROW EXECUTE FUNCTION guard_release_member();
CREATE TRIGGER release_level_snapshot_guard BEFORE INSERT OR UPDATE OR DELETE ON published_level_snapshots
    FOR EACH ROW EXECUTE FUNCTION guard_release_member();
CREATE TRIGGER release_topic_snapshot_guard BEFORE INSERT OR UPDATE OR DELETE ON published_topic_snapshots
    FOR EACH ROW EXECUTE FUNCTION guard_release_member();
CREATE TRIGGER release_character_snapshot_guard BEFORE INSERT OR UPDATE OR DELETE ON release_character_revisions
    FOR EACH ROW EXECUTE FUNCTION guard_release_member();
CREATE TRIGGER release_draft_topics_guard BEFORE INSERT OR UPDATE OR DELETE ON content_topic_drafts
    FOR EACH ROW EXECUTE FUNCTION guard_release_member();

CREATE FUNCTION guard_managed_draft_history() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP='DELETE' THEN RAISE EXCEPTION 'Managed draft history cannot be deleted'; END IF;
    IF OLD.release_id IS DISTINCT FROM NEW.release_id OR OLD.level_id IS DISTINCT FROM NEW.level_id
       OR OLD.closed_at IS NOT NULL THEN
        RAISE EXCEPTION 'Managed draft history is immutable';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER managed_draft_history_guard BEFORE UPDATE OR DELETE ON content_level_drafts
    FOR EACH ROW EXECUTE FUNCTION guard_managed_draft_history();

-- Fail closed until 08.02 implements snapshot validation, rights and public projection.
-- Do not allow a new managed release to become public through a partial implementation.
CREATE FUNCTION guard_managed_release_activation() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.status IS DISTINCT FROM OLD.status
       AND EXISTS(SELECT 1 FROM content_level_drafts WHERE release_id=OLD.id) THEN
        RAISE EXCEPTION 'Managed publication is not enabled';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER managed_release_activation_guard BEFORE UPDATE ON catalog_releases
    FOR EACH ROW EXECUTE FUNCTION guard_managed_release_activation();

CREATE FUNCTION guard_release_seal_insert() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    PERFORM 1 FROM catalog_releases WHERE id=NEW.release_id FOR UPDATE;
    IF NOT EXISTS(SELECT 1 FROM published_level_snapshots WHERE release_id=NEW.release_id) THEN
        RAISE EXCEPTION 'Release level snapshot required';
    END IF;
    IF NEW.word_count<>(SELECT count(*) FROM release_words WHERE release_id=NEW.release_id)
       OR NEW.character_count<>(SELECT count(*) FROM release_character_revisions WHERE release_id=NEW.release_id)
       OR NEW.link_count<>(SELECT count(*) FROM release_words rw JOIN word_character_links wc
           ON wc.word_id=rw.word_id AND wc.revision_no=rw.revision_no WHERE rw.release_id=NEW.release_id) THEN
        RAISE EXCEPTION 'Release seal count mismatch';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER release_seal_insert_guard BEFORE INSERT ON catalog_release_seals
    FOR EACH ROW EXECUTE FUNCTION guard_release_seal_insert();
