package com.laoban.learning.infrastructure.persistence;

import com.laoban.learning.application.port.out.D1AuthoringRepository;
import com.laoban.learning.domain.D1Authoring.Collection;
import com.laoban.learning.domain.D1Authoring.Item;
import com.laoban.learning.domain.D1Authoring.Ref;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcD1AuthoringRepository implements D1AuthoringRepository {
    private final JdbcTemplate jdbc;

    public JdbcD1AuthoringRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static void tx() {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("D1 authoring requires transaction");
    }

    @Override
    public boolean isD1(UUID draft) {
        tx();
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "SELECT EXISTS(SELECT 1 FROM learning_d1_authoring_drafts WHERE"
                                + " draft_id=?)",
                        Boolean.class,
                        draft));
    }

    @Override
    public void register(UUID draft) {
        tx();
        jdbc.update("INSERT INTO learning_d1_authoring_drafts(draft_id) VALUES (?)", draft);
    }

    @Override
    public Optional<Ref> current(UUID draft, Collection collection, UUID item) {
        tx();
        return jdbc
                .query(
                        """
                        SELECT item_id,revision FROM learning_d1_author_items
                        WHERE draft_id=? AND collection=? AND item_id=? AND active
                        """,
                        (r, i) ->
                                new Ref(r.getObject("item_id", UUID.class), r.getLong("revision")),
                        draft,
                        collection.name(),
                        item)
                .stream()
                .findFirst();
    }

    @Override
    public long highestRevision(UUID draft, Collection collection, UUID item) {
        tx();
        return jdbc.queryForObject(
                """
                SELECT coalesce(max(revision),0) FROM learning_d1_author_items
                WHERE draft_id=? AND collection=? AND item_id=?
                """,
                Long.class,
                draft,
                collection.name(),
                item);
    }

    @Override
    public boolean deactivate(UUID draft, Collection collection, Ref expected) {
        tx();
        return jdbc.update(
                        """
                        UPDATE learning_d1_author_items SET active=false
                        WHERE draft_id=? AND collection=? AND item_id=? AND revision=? AND active
                        """,
                        draft,
                        collection.name(),
                        expected.id(),
                        expected.revision())
                == 1;
    }

    @Override
    public void insert(UUID draft, UUID actor, Item item) {
        tx();
        jdbc.update(
                """
INSERT INTO learning_d1_author_items(draft_id,collection,item_id,revision,body,body_digest,created_by)
VALUES (?,?,?,?,CAST(? AS jsonb),?,?)
""",
                draft,
                item.collection().name(),
                item.ref().id(),
                item.ref().revision(),
                item.canonicalBody(),
                item.bodyDigest(),
                actor);
    }

    @Override
    public List<Item> list(UUID draft, Collection collection, UUID after, int limit) {
        tx();
        return jdbc.query(
                """
                SELECT item_id,revision,body::text,body_digest FROM learning_d1_author_items
                WHERE draft_id=? AND collection=? AND active
                    AND (CAST(? AS uuid) IS NULL OR item_id>CAST(? AS uuid))
                ORDER BY item_id LIMIT ?
                """,
                (r, i) ->
                        new Item(
                                collection,
                                new Ref(r.getObject("item_id", UUID.class), r.getLong("revision")),
                                r.getString("body"),
                                r.getString("body_digest")),
                draft,
                collection.name(),
                after,
                after,
                limit);
    }
}
