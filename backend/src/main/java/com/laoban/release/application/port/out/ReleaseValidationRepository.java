package com.laoban.release.application.port.out;

import com.laoban.release.domain.ReleaseValidation.*;

import java.util.Optional;
import java.util.UUID;

public interface ReleaseValidationRepository {
    Optional<Draft> draft(UUID levelId, UUID draftId);

    Candidate candidate(Draft draft);

    Candidate sealedCandidate(Draft draft);

    Optional<Rights> rights(UUID releaseId, String contentDigest);
}
