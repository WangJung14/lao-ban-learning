package com.laoban.learning.application.port.in;

import com.laoban.learning.domain.AuthoringDraft.Actor;
import com.laoban.learning.domain.D1Authoring.Summary;
import com.laoban.learning.domain.D1Editorial;

import java.util.UUID;

public interface D1AuthoringService {
    Summary create(Actor actor, UUID levelId, byte[] raw);

    Summary get(Actor actor, UUID draftId);

    Summary apply(Actor actor, UUID draftId, byte[] raw);

    D1Editorial.Receipt review(Actor actor, UUID draftId, byte[] raw);

    D1Editorial.RightsReceipt rights(Actor actor, UUID draftId, byte[] raw);

    String validate(Actor actor, UUID draftId, byte[] raw);

    /** Internal candidate write; not a public endpoint or publication. */
    com.laoban.learning.domain.D1Materialization.Receipt materialize(
            Actor actor, UUID draftId, long version);

    com.laoban.learning.domain.D1CandidateValidation.Report prepareCandidateValidation(
            Actor actor, UUID draftId, long version, UUID requestId);

    com.laoban.learning.domain.D1CandidateValidation.Decision reviewCandidateValidation(
            Actor actor,
            UUID draftId,
            com.laoban.learning.domain.D1CandidateValidation.Review command);

    com.laoban.learning.domain.D1CandidatePublication.Event activateCandidate(
            Actor actor,
            UUID draftId,
            com.laoban.learning.domain.D1CandidatePublication.Command command);

    String list(
            Actor actor, UUID draftId, String collection, long version, int limit, String cursor);
}
