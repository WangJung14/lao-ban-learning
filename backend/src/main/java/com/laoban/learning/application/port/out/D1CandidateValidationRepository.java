package com.laoban.learning.application.port.out;

import com.laoban.learning.domain.D1CandidateValidation.Decision;
import com.laoban.learning.domain.D1CandidateValidation.Report;

import java.util.Optional;
import java.util.UUID;

public interface D1CandidateValidationRepository {
    void insert(Report report);

    Optional<Report> report(UUID draftId, UUID id);

    Optional<Report> latest(UUID draftId);

    Optional<Decision> decision(UUID draftId, UUID id);

    Optional<Decision> latestDecision(UUID reportId);

    void insertDecision(Decision decision, String evidenceRef);
}
