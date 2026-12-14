package com.laoban.learning.application.port.out;

import com.laoban.learning.domain.AuthoringDraft.Snapshot;
import com.laoban.learning.domain.D1Authoring.Item;
import com.laoban.learning.domain.D1Editorial;

import java.util.List;
import java.util.UUID;

public interface D1EditorialCodec {
    D1Editorial.ReviewCommand review(byte[] raw);

    D1Editorial.ValidateCommand validate(byte[] raw);

    D1Editorial.RightsCommand rights(byte[] raw);

    D1Editorial.DraftPins reviewedPins(
            Snapshot draft, String contextJson, List<D1Editorial.ItemReviews> items);

    List<D1Editorial.Subject> subjects(Item item);

    D1Editorial.Subject templateSubject(
            Item item, List<D1Editorial.View> bundles, String contextJson);

    String reviewDigest(
            Snapshot draft,
            String context,
            D1Editorial.Subject subject,
            UUID reviewId,
            UUID reviewer,
            String decision);

    String contextDigest(String contextJson);

    com.laoban.learning.domain.D1Materialization.Plan materialization(
            Snapshot draft, String contextJson, List<D1Editorial.ItemReviews> items);

    String diagnostic(
            Snapshot draft,
            String contextJson,
            List<D1Editorial.ItemReviews> items,
            com.laoban.learning.domain.D1MediaEvidence.Result media,
            D1Editorial.RightsDecision rights);
}
