package com.laoban.learning.application.port.out;

import com.laoban.learning.domain.D1Authoring.Collection;
import com.laoban.learning.domain.D1Authoring.Item;
import com.laoban.learning.domain.D1Authoring.Ref;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface D1AuthoringRepository {
    boolean isD1(UUID draft);

    void register(UUID draft);

    Optional<Ref> current(UUID draft, Collection collection, UUID item);

    long highestRevision(UUID draft, Collection collection, UUID item);

    boolean deactivate(UUID draft, Collection collection, Ref expected);

    void insert(UUID draft, UUID actor, Item item);

    List<Item> list(UUID draft, Collection collection, UUID after, int limit);
}
