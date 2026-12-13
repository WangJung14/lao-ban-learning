package com.laoban.learning.application.port.out;

import com.laoban.learning.domain.AuthoringDraft.Snapshot;
import com.laoban.learning.domain.D1Authoring.Item;
import com.laoban.learning.domain.D1Editorial;

import java.util.List;
import java.util.UUID;

public interface D1EditorialCodec {
    D1Editorial.ReviewCommand review(byte[] raw);

    D1Editorial.ValidateCommand validate(byte[] raw);

    List<D1Editorial.Subject> subjects(Item item);

    D1Editorial.Subject templateSubject(Item item, List<D1Editorial.View> bundles);

    String reviewDigest(
            Snapshot draft,
            String context,
            D1Editorial.Subject subject,
            UUID reviewId,
            UUID reviewer,
            String decision);

    String diagnostic(Snapshot draft, String contextJson, List<Item> items);
}
