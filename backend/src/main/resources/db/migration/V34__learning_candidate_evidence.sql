-- Batch 02B: internal test-only evidence. Not a public release, rights grant or D1 approval.
CREATE TABLE learning_candidate_duties (
    actor_id uuid NOT NULL REFERENCES identity_users(id),
    duty varchar(16) NOT NULL CHECK (duty IN ('EDITORIAL','RIGHTS','REHEARSAL')),
    PRIMARY KEY (actor_id,duty)
);
-- No default grants. Deployment of a real duty policy is outside this candidate.
CREATE TABLE learning_candidate_reports (
    id uuid PRIMARY KEY,
    draft_id uuid NOT NULL REFERENCES learning_authoring_drafts(id),
    draft_version bigint NOT NULL CHECK (draft_version>0),
    content_pin varchar(64) NOT NULL CHECK (content_pin ~ '^[0-9a-f]{64}$'),
    rights_pin varchar(64) NOT NULL CHECK (rights_pin ~ '^[0-9a-f]{64}$'),
    catalog_words bigint NOT NULL CHECK (catalog_words>=0),
    bound_words bigint NOT NULL CHECK (bound_words>=0),
    complete_quizzes bigint NOT NULL CHECK (complete_quizzes>=0),
    missing_audio bigint NOT NULL CHECK (missing_audio>=0),
    missing_stroke bigint NOT NULL CHECK (missing_stroke>=0),
    ineligible_assets bigint NOT NULL CHECK (ineligible_assets>=0),
    catalog_rights_current boolean NOT NULL,
    actor_id uuid NOT NULL REFERENCES identity_users(id),
    sequence bigint GENERATED ALWAYS AS IDENTITY UNIQUE,
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    UNIQUE (id,draft_id),
    CHECK (complete_quizzes<=bound_words AND bound_words<=catalog_words)
);
CREATE INDEX learning_candidate_reports_draft_idx ON learning_candidate_reports(draft_id,sequence DESC);

CREATE TABLE learning_candidate_decisions (
    id uuid PRIMARY KEY,
    draft_id uuid NOT NULL,
    report_id uuid NOT NULL,
    duty varchar(16) NOT NULL CHECK (duty IN ('EDITORIAL','RIGHTS')),
    actor_id uuid NOT NULL REFERENCES identity_users(id),
    approved boolean NOT NULL,
    evidence_ref text NOT NULL CHECK (length(btrim(evidence_ref)) BETWEEN 1 AND 500),
    previous_id uuid,
    sequence bigint GENERATED ALWAYS AS IDENTITY UNIQUE,
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    UNIQUE (id,report_id,duty),
    FOREIGN KEY (report_id,draft_id) REFERENCES learning_candidate_reports(id,draft_id),
    FOREIGN KEY (previous_id,report_id,duty) REFERENCES learning_candidate_decisions(id,report_id,duty)
);
CREATE INDEX learning_candidate_decisions_latest_idx
    ON learning_candidate_decisions(report_id,duty,sequence DESC);

-- Rehearsal records are deliberately not learning releases; no distribution consumer exists.
CREATE TABLE learning_candidate_rehearsals (
    id uuid PRIMARY KEY,
    draft_id uuid NOT NULL REFERENCES learning_authoring_drafts(id),
    report_id uuid NOT NULL,
    editorial_id uuid NOT NULL,
    rights_id uuid NOT NULL,
    editorial_duty varchar(16) NOT NULL DEFAULT 'EDITORIAL' CHECK(editorial_duty='EDITORIAL'),
    rights_duty varchar(16) NOT NULL DEFAULT 'RIGHTS' CHECK(rights_duty='RIGHTS'),
    action varchar(16) NOT NULL CHECK(action IN ('PUBLISH_CHECK','ROLLBACK_CHECK')),
    actor_id uuid NOT NULL REFERENCES identity_users(id),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    distribution_authorized boolean NOT NULL DEFAULT false CHECK(NOT distribution_authorized),
    FOREIGN KEY (report_id,draft_id) REFERENCES learning_candidate_reports(id,draft_id),
    FOREIGN KEY (editorial_id,report_id,editorial_duty) REFERENCES learning_candidate_decisions(id,report_id,duty),
    FOREIGN KEY (rights_id,report_id,rights_duty) REFERENCES learning_candidate_decisions(id,report_id,duty)
);
CREATE INDEX learning_candidate_rehearsals_draft_idx ON learning_candidate_rehearsals(draft_id);

CREATE TABLE learning_candidate_command_receipts (
    actor_id uuid NOT NULL REFERENCES identity_users(id),
    draft_id uuid NOT NULL REFERENCES learning_authoring_drafts(id),
    request_id uuid NOT NULL,
    operation varchar(24) NOT NULL CHECK(operation IN ('VALIDATE','EDITORIAL','RIGHTS','PUBLISH_CHECK','ROLLBACK_CHECK')),
    payload_pin varchar(64) NOT NULL CHECK(payload_pin ~ '^[0-9a-f]{64}$'),
    result_id uuid NOT NULL,
    PRIMARY KEY(actor_id,draft_id,request_id)
);
CREATE TRIGGER learning_candidate_reports_immutable BEFORE UPDATE OR DELETE ON learning_candidate_reports
    FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();
CREATE TRIGGER learning_candidate_decisions_immutable BEFORE UPDATE OR DELETE ON learning_candidate_decisions
    FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();
CREATE TRIGGER learning_candidate_rehearsals_immutable BEFORE UPDATE OR DELETE ON learning_candidate_rehearsals
    FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();
CREATE TRIGGER learning_candidate_receipts_immutable BEFORE UPDATE OR DELETE ON learning_candidate_command_receipts
    FOR EACH ROW EXECUTE FUNCTION reject_content_revision_mutation();

-- Typed pins, not arbitrary client JSON. Every row uses only fixed-format IDs,
-- positive revision numbers, hashes, enum tags and explicit null markers.
CREATE VIEW learning_candidate_content_pins AS
SELECT w.draft_id, 'WORD'::text AS kind, w.word_id::text AS pin_key,
    concat_ws(':',w.word_revision_no,w.target_id,w.target_revision_no,t.semantic_digest,
      w.card_id,w.card_semantic_version,c.semantic_digest,c.rubric_id,c.rubric_revision_no,r.semantic_digest,
      c.review_policy_id,c.review_policy_revision_no,p.semantic_digest) AS pin_value
FROM learning_authoring_words w
JOIN learning_target_revisions t ON t.target_id=w.target_id AND t.revision_no=w.target_revision_no
JOIN learning_card_versions c ON c.card_id=w.card_id AND c.semantic_version=w.card_semantic_version
JOIN learning_rubric_revisions r ON r.rubric_id=c.rubric_id AND r.revision_no=c.rubric_revision_no
JOIN learning_review_policies p ON p.policy_id=c.review_policy_id AND p.revision_no=c.review_policy_revision_no
UNION ALL
SELECT q.draft_id,'QUIZ',concat_ws(':',q.word_id,q.question_kind),
    concat_ws(':',q.template_id,q.template_revision_no,t.semantic_digest,q.rubric_id,q.rubric_revision_no,
       r.semantic_digest,coalesce(r.audio_asset_id::text,'ABSENT'))
FROM learning_authoring_quizzes q
JOIN learning_quiz_templates t ON t.template_id=q.template_id AND t.revision_no=q.template_revision_no
JOIN learning_rubric_revisions r ON r.rubric_id=q.rubric_id AND r.revision_no=q.rubric_revision_no
UNION ALL
SELECT w.draft_id,'OCCURRENCE',concat_ws(':',w.word_id,c.codepoint_position),
    concat_ws(':',c.character_id,c.character_revision_no,coalesce(c.stroke_asset_id::text,'ABSENT'),
        coalesce(c.declared_stroke_count::text,'ABSENT'),c.eligibility_status)
FROM learning_authoring_words w
JOIN learning_character_occurrences c ON c.word_id=w.word_id AND c.word_revision_no=w.word_revision_no
UNION ALL
SELECT w.draft_id,'LEXICAL_AUDIO',concat_ws(':',w.word_id,a.id),
    concat_ws(':',a.id,coalesce(a.audio_asset_id::text,'ABSENT'),coalesce(a.asset_object_sha256,'ABSENT'),
      a.eligibility_status)
FROM learning_authoring_words w
JOIN learning_target_revisions t ON t.target_id=w.target_id AND t.revision_no=w.target_revision_no
JOIN learning_audio_links a ON a.target_id=w.target_id AND a.target_revision_no=w.target_revision_no
    AND a.reading_role='LEXICAL' AND a.canonical_reading_key=t.canonical_reading;

CREATE VIEW learning_candidate_selected_assets AS
SELECT q.draft_id,r.audio_asset_id AS asset_id
FROM learning_authoring_quizzes q
JOIN learning_rubric_revisions r ON r.rubric_id=q.rubric_id AND r.revision_no=q.rubric_revision_no
WHERE r.audio_asset_id IS NOT NULL
UNION
SELECT w.draft_id,c.stroke_asset_id
FROM learning_authoring_words w
JOIN learning_character_occurrences c ON c.word_id=w.word_id AND c.word_revision_no=w.word_revision_no
WHERE c.stroke_asset_id IS NOT NULL
UNION
SELECT w.draft_id,a.audio_asset_id
FROM learning_authoring_words w
JOIN learning_target_revisions t ON t.target_id=w.target_id AND t.revision_no=w.target_revision_no
JOIN learning_audio_links a ON a.target_id=w.target_id AND a.target_revision_no=w.target_revision_no
    AND a.reading_role='LEXICAL' AND a.canonical_reading_key=t.canonical_reading
WHERE a.audio_asset_id IS NOT NULL;
