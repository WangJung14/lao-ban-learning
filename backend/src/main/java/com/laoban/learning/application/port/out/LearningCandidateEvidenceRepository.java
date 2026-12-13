package com.laoban.learning.application.port.out;

import com.laoban.learning.domain.AuthoringDraft;
import com.laoban.learning.domain.CandidateEvidence.Decision;
import com.laoban.learning.domain.CandidateEvidence.Duty;
import com.laoban.learning.domain.CandidateEvidence.Receipt;
import com.laoban.learning.domain.CandidateEvidence.Rehearse;
import com.laoban.learning.domain.CandidateEvidence.Report;
import com.laoban.learning.domain.CandidateEvidence.Review;
import com.laoban.learning.domain.CandidateEvidence.Snapshot;

import java.util.Optional;
import java.util.UUID;

public interface LearningCandidateEvidenceRepository {
    boolean lockAdmins(UUID actor, UUID reviewer, UUID rightsActor);
    boolean lockDuty(UUID actor, Duty duty);
    boolean hasEdited(UUID actor, UUID draftId);
    Snapshot capture(AuthoringDraft.Snapshot draft, AuthoringDraft.Coverage coverage);
    void insertReport(Report report);
    Optional<Report> report(UUID draftId, UUID reportId);
    Optional<Decision> decision(UUID id);
    Optional<Decision> latestDecision(UUID reportId, Duty duty);
    void insertDecision(UUID id, UUID actor, Review review);
    void insertRehearsal(UUID id, UUID actor, Rehearse command);
    Optional<Receipt> receipt(UUID actor, UUID draftId, UUID requestId);
    void record(UUID actor, UUID draftId, UUID requestId, Receipt receipt);
}
