package com.laoban.learning.application.port.out;

import com.laoban.learning.domain.AuthoringDraft.Snapshot;
import com.laoban.learning.domain.D1Authoring.Collection;
import com.laoban.learning.domain.D1Authoring.Item;
import com.laoban.learning.domain.D1Editorial;
import com.laoban.learning.domain.D1Editorial.Review;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface D1EditorialRepository {
    String contextDigest(Snapshot draft);

    String contextJson(Snapshot draft);

    Optional<Item> item(UUID draft, Collection collection, UUID id);

    List<Item> allItems(UUID draft);

    boolean hasAuthored(UUID draft, UUID actor);

    Optional<Review> latest(UUID draft, String key);

    List<Review> latestForDraft(UUID draft);

    Optional<Review> review(UUID draft, UUID id);

    void insert(Review review, String evidenceRef);

    Optional<D1Editorial.RightsDecision> latestRights(UUID draft);

    Optional<D1Editorial.RightsDecision> rights(UUID draft, UUID id);

    void insertRights(D1Editorial.RightsDecision decision, String evidenceRef);

    void diagnostic(UUID id, UUID draft, long version, UUID actor, String response);

    Optional<String> diagnostic(UUID draft, UUID id);
}
