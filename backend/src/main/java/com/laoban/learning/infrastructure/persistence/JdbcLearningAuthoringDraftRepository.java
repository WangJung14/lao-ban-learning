package com.laoban.learning.infrastructure.persistence;

import com.laoban.learning.application.port.out.LearningAuthoringDraftRepository;
import com.laoban.learning.domain.AuthoringDraft.Actor;
import com.laoban.learning.domain.AuthoringDraft.CatalogPin;
import com.laoban.learning.domain.AuthoringDraft.Coverage;
import com.laoban.learning.domain.AuthoringDraft.Create;
import com.laoban.learning.domain.AuthoringDraft.QuizPin;
import com.laoban.learning.domain.AuthoringDraft.Receipt;
import com.laoban.learning.domain.AuthoringDraft.Ref;
import com.laoban.learning.domain.AuthoringDraft.Snapshot;
import com.laoban.learning.domain.AuthoringDraft.WordBinding;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcLearningAuthoringDraftRepository implements LearningAuthoringDraftRepository {
    private final JdbcTemplate jdbc;

    public JdbcLearningAuthoringDraftRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static UUID id(ResultSet row, String name) throws SQLException {
        return row.getObject(name, UUID.class);
    }

    private static void inTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Authoring repository requires a transaction");
        }
    }

    @Override
    public boolean isD1Draft(UUID draftId) {
        inTransaction();
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "SELECT EXISTS(SELECT 1 FROM learning_d1_authoring_drafts WHERE"
                                + " draft_id=?)",
                        Boolean.class,
                        draftId));
    }

    @Override
    public boolean lockActiveAdmin(Actor actor) {
        inTransaction();
        if (jdbc.query(
                        """
                        SELECT id FROM identity_users
                        WHERE id=? AND role='ADMIN' AND status='ACTIVE' FOR SHARE
                        """,
                        (r, i) -> id(r, "id"),
                        actor.userId())
                .isEmpty()) return false;
        return !jdbc.query(
                        """
                        SELECT id FROM identity_sessions
                        WHERE id=? AND user_id=? AND access_token_id=? AND revoked_at IS NULL
                          AND access_expires_at>clock_timestamp() FOR SHARE
                        """,
                        (r, i) -> id(r, "id"),
                        actor.sessionId(),
                        actor.userId(),
                        actor.accessTokenId())
                .isEmpty();
    }

    @Override
    public boolean lockCatalog(CatalogPin pin) {
        inTransaction();
        if (jdbc.query(
                        """
                        SELECT c.id FROM curriculums c JOIN levels l ON l.curriculum_id=c.id
                        WHERE l.id=? AND NOT c.archived FOR SHARE OF c
                        """,
                        (r, i) -> id(r, "id"),
                        pin.levelId())
                .isEmpty()) return false;
        if (jdbc.query(
                        """
                        SELECT id FROM levels WHERE id=? AND NOT archived FOR UPDATE
                        """,
                        (r, i) -> id(r, "id"),
                        pin.levelId())
                .isEmpty()) return false;
        if (jdbc.query(
                        """
SELECT id FROM catalog_releases WHERE id=? AND level_id=? AND status='PUBLISHED'
FOR UPDATE
""",
                        (r, i) -> id(r, "id"),
                        pin.releaseId(),
                        pin.levelId())
                .isEmpty()) return false;
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        """
                        SELECT EXISTS (SELECT 1 FROM catalog_release_seals
                            WHERE release_id=? AND content_digest=? AND kind='MANAGED')
                        """,
                        Boolean.class,
                        pin.releaseId(),
                        pin.contentDigest()));
    }

    @Override
    public Optional<Snapshot> find(UUID draftId, boolean lock) {
        inTransaction();
        return jdbc
                .query(
                        """
                        SELECT id,reserved_release_id,level_id,catalog_release_id,catalog_digest,
                               version_code,row_version,closed_at
                        FROM learning_authoring_drafts WHERE id=?
                        """
                                + (lock ? " FOR UPDATE" : ""),
                        (r, i) ->
                                new Snapshot(
                                        id(r, "id"),
                                        id(r, "reserved_release_id"),
                                        new CatalogPin(
                                                id(r, "level_id"),
                                                id(r, "catalog_release_id"),
                                                r.getString("catalog_digest")),
                                        r.getString("version_code"),
                                        r.getLong("row_version"),
                                        r.getTimestamp("closed_at") != null),
                        draftId)
                .stream()
                .findFirst();
    }

    @Override
    public Optional<Receipt> receipt(UUID actor, String operation, UUID resource, UUID request) {
        inTransaction();
        return jdbc
                .query(
                        """
SELECT draft_id,result_version,payload_digest FROM learning_authoring_receipts
WHERE actor_id=? AND operation=? AND resource_id=? AND request_id=?
""",
                        (r, i) ->
                                new Receipt(
                                        id(r, "draft_id"),
                                        r.getLong("result_version"),
                                        r.getString("payload_digest")),
                        actor,
                        operation,
                        resource,
                        request)
                .stream()
                .findFirst();
    }

    @Override
    public boolean openDraftExists(UUID levelId) {
        inTransaction();
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        """
                        SELECT EXISTS (SELECT 1 FROM learning_authoring_drafts
                            WHERE level_id=? AND closed_at IS NULL)
                        """,
                        Boolean.class,
                        levelId));
    }

    @Override
    public void insertDraft(UUID draftId, UUID reservedReleaseId, UUID actor, Create command) {
        inTransaction();
        jdbc.update(
                """
INSERT INTO learning_authoring_drafts
    (id,reserved_release_id,level_id,catalog_release_id,catalog_digest,version_code,created_by)
VALUES (?,?,?,?,?,?,?)
""",
                draftId,
                reservedReleaseId,
                command.dependency().levelId(),
                command.dependency().releaseId(),
                command.dependency().contentDigest(),
                command.versionCode(),
                actor);
    }

    @Override
    public Optional<Ref> boundCard(UUID draftId, UUID wordId) {
        inTransaction();
        return jdbc
                .query(
                        """
                        SELECT card_id,card_semantic_version FROM learning_authoring_words
                        WHERE draft_id=? AND word_id=?
                        """,
                        (r, i) -> new Ref(id(r, "card_id"), r.getInt("card_semantic_version")),
                        draftId,
                        wordId)
                .stream()
                .findFirst();
    }

    @Override
    public void removeWord(UUID draftId, UUID wordId) {
        inTransaction();
        jdbc.update(
                "DELETE FROM learning_authoring_quizzes WHERE draft_id=? AND word_id=?",
                draftId,
                wordId);
        jdbc.update(
                "DELETE FROM learning_authoring_words WHERE draft_id=? AND word_id=?",
                draftId,
                wordId);
    }

    @Override
    public boolean insertWord(UUID draftId, UUID catalogReleaseId, UUID wordId, Ref card) {
        inTransaction();
        return jdbc.update(
                        """
INSERT INTO learning_authoring_words
    (draft_id,catalog_release_id,word_id,word_revision_no,target_id,target_revision_no,
     card_id,card_semantic_version)
SELECT ?,rw.release_id,rw.word_id,rw.revision_no,t.target_id,t.revision_no,
       cv.card_id,cv.semantic_version
FROM learning_card_versions cv
JOIN learning_target_revisions t ON t.target_id=cv.target_id AND t.revision_no=cv.target_revision_no
JOIN release_words rw ON rw.word_id=t.word_id AND rw.revision_no=t.word_revision_no
JOIN learning_targets h ON h.id=t.target_id AND h.is_primary
WHERE rw.release_id=? AND rw.word_id=? AND cv.card_id=? AND cv.semantic_version=?
""",
                        draftId,
                        catalogReleaseId,
                        wordId,
                        card.id(),
                        card.revision())
                == 1;
    }

    @Override
    public boolean insertQuiz(UUID draftId, UUID wordId, QuizPin quiz) {
        inTransaction();
        return jdbc.update(
                        """
INSERT INTO learning_authoring_quizzes
    (draft_id,word_id,target_id,target_revision_no,question_kind,template_id,
     template_revision_no,rubric_id,rubric_revision_no)
SELECT w.draft_id,w.word_id,w.target_id,w.target_revision_no,q.question_kind,
       q.template_id,q.revision_no,q.rubric_id,q.rubric_revision_no
FROM learning_authoring_words w
JOIN learning_rubric_revisions r ON r.target_id=w.target_id AND r.target_revision_no=w.target_revision_no
JOIN learning_quiz_templates q ON q.rubric_id=r.rubric_id AND q.rubric_revision_no=r.revision_no
    AND q.question_kind=r.question_kind
WHERE w.draft_id=? AND w.word_id=? AND q.template_id=? AND q.revision_no=? AND q.question_kind=?
""",
                        draftId,
                        wordId,
                        quiz.template().id(),
                        quiz.template().revision(),
                        quiz.kind().name())
                == 1;
    }

    @Override
    public boolean advance(UUID draftId, long expectedVersion) {
        inTransaction();
        return jdbc.update(
                        """
                        UPDATE learning_authoring_drafts SET row_version=row_version+1
                        WHERE id=? AND row_version=? AND closed_at IS NULL
                        """,
                        draftId,
                        expectedVersion)
                == 1;
    }

    @Override
    public void record(UUID actor, String operation, UUID resource, UUID request, Receipt receipt) {
        inTransaction();
        jdbc.update(
                """
INSERT INTO learning_authoring_receipts
    (actor_id,operation,resource_id,request_id,payload_digest,draft_id,result_version)
VALUES (?,?,?,?,?,?,?)
""",
                actor,
                operation,
                resource,
                request,
                receipt.payloadDigest(),
                receipt.draftId(),
                receipt.version());
    }

    @Override
    public void audit(
            UUID actor, UUID draftId, String action, Long before, long after, String reason) {
        inTransaction();
        jdbc.update(
                """
INSERT INTO content_audit_logs (id,actor_id,action,entity_type,entity_id,before_data,after_data,reason)
VALUES (?,?,?,'LEARNING_DRAFT',?,
    CASE WHEN CAST(? AS bigint) IS NULL THEN NULL
         ELSE jsonb_build_object('rowVersion',CAST(? AS bigint)) END,
    jsonb_build_object('rowVersion',CAST(? AS bigint)),?)
""",
                UUID.randomUUID(),
                actor,
                action,
                draftId,
                before,
                before,
                after,
                reason);
    }

    @Override
    public List<WordBinding> list(UUID draftId, UUID afterWord, int limit) {
        inTransaction();
        return jdbc.query(
                """
SELECT word_id,word_revision_no,target_id,target_revision_no,card_id,card_semantic_version
FROM learning_authoring_words
WHERE draft_id=? AND (CAST(? AS uuid) IS NULL OR word_id>CAST(? AS uuid))
ORDER BY word_id LIMIT ?
""",
                (r, i) ->
                        new WordBinding(
                                id(r, "word_id"),
                                r.getInt("word_revision_no"),
                                new Ref(id(r, "target_id"), r.getInt("target_revision_no")),
                                new Ref(id(r, "card_id"), r.getInt("card_semantic_version"))),
                draftId,
                afterWord,
                afterWord,
                limit);
    }

    @Override
    public Coverage coverage(UUID draftId, UUID catalogReleaseId) {
        inTransaction();
        return jdbc.queryForObject(
                """
                SELECT (SELECT count(*) FROM release_words WHERE release_id=?) AS expected,
                       (SELECT count(*) FROM learning_authoring_words WHERE draft_id=?) AS bound,
                       (SELECT count(*) FROM (
                           SELECT word_id FROM learning_authoring_quizzes WHERE draft_id=?
                           GROUP BY word_id HAVING count(*)=4
                       ) complete_words) AS complete
                """,
                (r, i) ->
                        new Coverage(
                                r.getLong("expected"), r.getLong("bound"), r.getLong("complete")),
                catalogReleaseId,
                draftId,
                draftId);
    }
}
