ALTER TABLE content_import_jobs ADD COLUMN apply_actor_id uuid REFERENCES identity_users(id);
ALTER TABLE content_import_jobs ADD CONSTRAINT import_attempt_limit CHECK(attempt BETWEEN 0 AND 3);
ALTER TABLE content_import_jobs ADD CONSTRAINT import_commit_count CHECK(committed_items=0 OR (status='COMPLETED' AND committed_items=total_items));
ALTER TABLE content_import_jobs ADD CONSTRAINT import_claim_state CHECK(
 (status='PROCESSING' AND claim_id IS NOT NULL AND lease_until IS NOT NULL AND apply_actor_id IS NOT NULL)
 OR (status<>'PROCESSING' AND claim_id IS NULL AND lease_until IS NULL)
);
