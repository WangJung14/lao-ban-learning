package com.laoban.learning.application.port.out;

import com.laoban.learning.domain.AuthoringDraft.Snapshot;
import com.laoban.learning.domain.D1AudioAttestation.Candidate;
import com.laoban.learning.domain.D1AudioAttestation.Command;
import com.laoban.learning.domain.D1AudioAttestation.Receipt;

import java.util.Optional;
import java.util.UUID;

public interface D1AudioAttestationRepository {
    Optional<Candidate> capture(Snapshot draft, Command command);

    Optional<Receipt> receipt(UUID draft, UUID reviewer, UUID request);

    Optional<UUID> latest(UUID draft, UUID reading, UUID association);

    Receipt insert(UUID id, UUID reviewer, Candidate candidate, Command command);
}
