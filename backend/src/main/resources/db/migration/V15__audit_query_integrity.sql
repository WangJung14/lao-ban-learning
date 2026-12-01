ALTER TABLE content_audit_logs ADD COLUMN actor_username varchar(32);
ALTER TABLE content_audit_logs ADD COLUMN authorized_role varchar(20) NOT NULL DEFAULT 'ADMIN' CHECK(authorized_role='ADMIN');
ALTER TABLE content_audit_logs ADD COLUMN correlation_id uuid;
CREATE INDEX content_audit_actor_idx ON content_audit_logs(actor_id,created_at DESC);
CREATE INDEX content_audit_entity_idx ON content_audit_logs(entity_type,entity_id,created_at DESC);
CREATE INDEX content_audit_action_idx ON content_audit_logs(action,created_at DESC);
CREATE TRIGGER content_audit_immutable BEFORE UPDATE OR DELETE ON content_audit_logs
 FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();
