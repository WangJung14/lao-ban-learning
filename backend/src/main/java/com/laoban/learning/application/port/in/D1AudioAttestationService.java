package com.laoban.learning.application.port.in;

import com.laoban.learning.domain.AuthoringDraft.Actor;
import com.laoban.learning.domain.D1AudioAttestation.Command;
import com.laoban.learning.domain.D1AudioAttestation.Receipt;

import java.util.UUID;

/** Internal independent review input; deliberately not an HTTP endpoint or a rights grant. */
public interface D1AudioAttestationService {
    Receipt decide(Actor reviewer, UUID draftId, Command command);
}
