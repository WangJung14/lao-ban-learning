-- Immutable internal reviewed graph. Not a release or a distribution grant.
CREATE TABLE learning_d1_materializations (
 id uuid PRIMARY KEY,
 draft_id uuid NOT NULL REFERENCES learning_d1_authoring_drafts(draft_id),
 draft_version bigint NOT NULL CHECK(draft_version>0),
 content_digest varchar(64) NOT NULL CHECK(content_digest ~ '^[0-9a-f]{64}$'),
 context_digest varchar(64) NOT NULL CHECK(context_digest ~ '^[0-9a-f]{64}$'),
 review_set_digest varchar(64) NOT NULL CHECK(review_set_digest ~ '^[0-9a-f]{64}$'),
 actor_id uuid NOT NULL REFERENCES identity_users(id),
 created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 UNIQUE(draft_id,draft_version,content_digest,context_digest,review_set_digest)
);
CREATE TRIGGER learning_d1_materialization_version BEFORE INSERT ON learning_d1_materializations
 FOR EACH ROW EXECUTE FUNCTION guard_learning_d1_evidence_version();
CREATE TRIGGER learning_d1_materialization_immutable BEFORE UPDATE OR DELETE ON learning_d1_materializations
 FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();
CREATE TABLE learning_d1_materialized_items (
 materialization_id uuid NOT NULL REFERENCES learning_d1_materializations(id),
 collection varchar(20) NOT NULL CHECK(collection IN
 ('targets','readings','rubrics','templates','cards','policies','compatibility','bundles')),
 item_id uuid NOT NULL,
 revision bigint NOT NULL CHECK(revision BETWEEN 1 AND 9007199254740991),
 body jsonb NOT NULL CHECK(jsonb_typeof(body)='object'),
 review_id uuid NOT NULL REFERENCES learning_d1_item_reviews(id),
 review_digest varchar(64) NOT NULL CHECK(review_digest ~ '^[0-9a-f]{64}$'),
 PRIMARY KEY(materialization_id,collection,item_id,revision),
 UNIQUE(materialization_id,collection,item_id)
);
CREATE TABLE learning_d1_materialized_edges (
 materialization_id uuid NOT NULL,
 from_collection varchar(20) NOT NULL,
 from_id uuid NOT NULL,
 from_revision bigint NOT NULL,
 relation varchar(24) NOT NULL,
 to_collection varchar(20) NOT NULL,
 to_id uuid NOT NULL,
 to_revision bigint NOT NULL,
 PRIMARY KEY(materialization_id,from_collection,from_id,from_revision,relation,to_collection,to_id,to_revision),
 FOREIGN KEY(materialization_id,from_collection,from_id,from_revision)
 REFERENCES learning_d1_materialized_items(materialization_id,collection,item_id,revision),
 FOREIGN KEY(materialization_id,to_collection,to_id,to_revision)
 REFERENCES learning_d1_materialized_items(materialization_id,collection,item_id,revision)
);
CREATE TRIGGER learning_d1_materialized_item_immutable BEFORE UPDATE OR DELETE ON learning_d1_materialized_items
 FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();
CREATE TRIGGER learning_d1_materialized_edge_immutable BEFORE UPDATE OR DELETE ON learning_d1_materialized_edges
 FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();
CREATE FUNCTION guard_learning_d1_materialized_item() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE root learning_d1_materializations%ROWTYPE; ref jsonb;
BEGIN
 SELECT * INTO STRICT root FROM learning_d1_materializations WHERE id=NEW.materialization_id;
 PERFORM 1 FROM learning_authoring_drafts WHERE id=root.draft_id AND row_version=root.draft_version
 AND closed_at IS NULL FOR UPDATE;
 IF NOT FOUND THEN RAISE EXCEPTION 'Materialization stale'; END IF;
 ref := CASE WHEN NEW.collection='compatibility' THEN NEW.body->'card' ELSE NEW.body->'ref' END;
 IF ref->>'id' IS DISTINCT FROM NEW.item_id::text OR
 (CASE WHEN NEW.collection IN ('cards','compatibility') THEN ref->>'semanticVersion'
 ELSE ref->>'revision' END) IS DISTINCT FROM NEW.revision::text
 THEN RAISE EXCEPTION 'Materialized identity mismatch'; END IF;
 IF NOT EXISTS (SELECT 1 FROM learning_d1_item_reviews r
 JOIN identity_users u ON u.id=r.reviewer_id AND u.status='ACTIVE' AND u.role='ADMIN'
 JOIN learning_candidate_duties d ON d.actor_id=u.id AND d.duty='EDITORIAL'
 WHERE r.id=NEW.review_id AND r.draft_id=root.draft_id AND r.draft_version=root.draft_version
 AND r.context_digest=root.context_digest AND r.review_digest=NEW.review_digest
 AND (CASE WHEN NEW.collection='bundles' THEN r.subject->'bundle' ELSE r.subject END)=ref
 AND r.decision='APPROVED' AND r.id=(SELECT x.id FROM learning_d1_item_reviews x
 WHERE x.draft_id=r.draft_id AND x.subject_key=r.subject_key ORDER BY x.sequence DESC LIMIT 1))
 THEN RAISE EXCEPTION 'Materialized review stale'; END IF;
 RETURN NEW;
END;
$$;
CREATE TRIGGER learning_d1_materialized_item_guard BEFORE INSERT ON learning_d1_materialized_items
 FOR EACH ROW EXECUTE FUNCTION guard_learning_d1_materialized_item();

-- A snapshot is complete exactly once; no members/edges can be appended after sealing.
CREATE TABLE learning_d1_materialization_seals (
 materialization_id uuid PRIMARY KEY REFERENCES learning_d1_materializations(id),
 member_count integer NOT NULL CHECK(member_count>0),
 edge_count integer NOT NULL CHECK(edge_count>=0)
);
CREATE TRIGGER learning_d1_materialization_seal_immutable BEFORE UPDATE OR DELETE ON learning_d1_materialization_seals
 FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();
CREATE FUNCTION guard_learning_d1_materialization_open() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 PERFORM 1 FROM learning_d1_materializations WHERE id=NEW.materialization_id FOR UPDATE;
 IF EXISTS(SELECT 1 FROM learning_d1_materialization_seals WHERE materialization_id=NEW.materialization_id)
 THEN RAISE EXCEPTION 'Materialization already sealed'; END IF;
 RETURN NEW;
END;
$$;
CREATE TRIGGER learning_d1_member_open BEFORE INSERT ON learning_d1_materialized_items
 FOR EACH ROW EXECUTE FUNCTION guard_learning_d1_materialization_open();
CREATE TRIGGER learning_d1_edge_open BEFORE INSERT ON learning_d1_materialized_edges
 FOR EACH ROW EXECUTE FUNCTION guard_learning_d1_materialization_open();
CREATE FUNCTION guard_learning_d1_materialization_seal() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 PERFORM 1 FROM learning_d1_materializations WHERE id=NEW.materialization_id FOR UPDATE;
 IF NEW.member_count<>(SELECT count(*) FROM learning_d1_materialized_items WHERE materialization_id=NEW.materialization_id)
 OR NEW.edge_count<>(SELECT count(*) FROM learning_d1_materialized_edges WHERE materialization_id=NEW.materialization_id)
 THEN RAISE EXCEPTION 'Materialization counts differ'; END IF;
 RETURN NEW;
END;
$$;
CREATE TRIGGER learning_d1_seal_count BEFORE INSERT ON learning_d1_materialization_seals
 FOR EACH ROW EXECUTE FUNCTION guard_learning_d1_materialization_seal();
CREATE FUNCTION require_learning_d1_materialization_seal() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF NOT EXISTS(SELECT 1 FROM learning_d1_materialization_seals WHERE materialization_id=NEW.id)
 THEN RAISE EXCEPTION 'Incomplete materialization cannot commit'; END IF;
 RETURN NEW;
END;
$$;
CREATE CONSTRAINT TRIGGER learning_d1_materialization_complete AFTER INSERT ON learning_d1_materializations
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION require_learning_d1_materialization_seal();
