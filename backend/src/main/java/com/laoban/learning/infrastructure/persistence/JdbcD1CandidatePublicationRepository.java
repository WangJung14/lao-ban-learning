package com.laoban.learning.infrastructure.persistence;

import com.laoban.learning.application.port.out.D1CandidatePublicationRepository;
import com.laoban.learning.domain.D1CandidatePublication.Action;
import com.laoban.learning.domain.D1CandidatePublication.Active;
import com.laoban.learning.domain.D1CandidatePublication.Event;
import com.laoban.learning.domain.D1CandidatePublication.Release;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcD1CandidatePublicationRepository implements D1CandidatePublicationRepository {
    private final JdbcTemplate jdbc;

    public JdbcD1CandidatePublicationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static void tx() {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Candidate publication requires transaction");
    }

    @Override
    public Active active(UUID levelId) {
        tx();
        return jdbc
                .query(
                        """
SELECT release_id,activation_sequence FROM learning_d1_candidate_activations WHERE level_id=?
ORDER BY activation_sequence DESC LIMIT 1
""",
                        (r, i) -> new Active(r.getObject(1, UUID.class), r.getLong(2)),
                        levelId)
                .stream()
                .findFirst()
                .orElse(new Active(null, 0));
    }

    @Override
    public Optional<Release> release(UUID id) {
        tx();
        return jdbc
                .query(
                        "SELECT * FROM learning_d1_candidate_releases WHERE id=?",
                        (r, i) ->
                                new Release(
                                        r.getObject("id", UUID.class),
                                                r.getObject("draft_id", UUID.class),
                                        r.getObject("level_id", UUID.class),
                                                r.getObject("report_id", UUID.class),
                                        r.getObject("decision_id", UUID.class),
                                                r.getObject("actor_id", UUID.class)),
                        id)
                .stream()
                .findFirst();
    }

    @Override
    public void insertRelease(Release r) {
        tx();
        jdbc.update(
                """
INSERT INTO learning_d1_candidate_releases(id,draft_id,level_id,report_id,decision_id,actor_id)
VALUES (?,?,?,?,?,?)
""",
                r.id(),
                r.draftId(),
                r.levelId(),
                r.reportId(),
                r.decisionId(),
                r.actorId());
    }

    @Override
    public void insertEvent(Event e) {
        tx();
        jdbc.update(
                """
INSERT INTO learning_d1_candidate_activations
(id,level_id,release_id,previous_release_id,activation_sequence,action,actor_id)
VALUES (?,?,?,?,?,?,?)
""",
                e.id(),
                e.levelId(),
                e.releaseId(),
                e.previousReleaseId(),
                e.sequence(),
                e.action().name(),
                e.actorId());
    }

    @Override
    public Optional<Event> event(UUID id) {
        tx();
        return jdbc
                .query(
                        "SELECT * FROM learning_d1_candidate_activations WHERE id=?",
                        (r, i) ->
                                new Event(
                                        r.getObject("id", UUID.class),
                                        r.getObject("level_id", UUID.class),
                                        r.getObject("release_id", UUID.class),
                                        r.getObject("previous_release_id", UUID.class),
                                        r.getLong("activation_sequence"),
                                        Action.valueOf(r.getString("action")),
                                        r.getObject("actor_id", UUID.class)),
                        id)
                .stream()
                .findFirst();
    }
}
