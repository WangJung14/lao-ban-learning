package com.laoban.learning.application.port.in;

import com.laoban.learning.domain.AuthoringDraft.Actor;
import com.laoban.learning.domain.CandidateEvidence.Activation;
import com.laoban.learning.domain.CandidateEvidence.Rehearse;
import com.laoban.learning.domain.CandidateEvidence.Report;
import com.laoban.learning.domain.CandidateEvidence.Result;
import com.laoban.learning.domain.CandidateEvidence.Review;
import com.laoban.learning.domain.CandidateEvidence.Validate;

import java.util.UUID;

/** Test-only internal use cases; no route registration or publication authority. */
public interface LearningCandidateEvidenceService {
    Result validate(Actor actor, Validate command);

    Report getReport(Actor actor, UUID draftId, UUID reportId);

    Result review(Actor actor, Review command);

    Result rehearse(Actor actor, Rehearse command);

    Result simulateActivation(Actor actor, Activation command);
}
