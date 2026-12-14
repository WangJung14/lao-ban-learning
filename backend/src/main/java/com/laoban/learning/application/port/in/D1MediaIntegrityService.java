package com.laoban.learning.application.port.in;

import com.laoban.learning.domain.AuthoringDraft.Actor;
import com.laoban.learning.domain.D1MediaEvidence.Result;

import java.util.UUID;

public interface D1MediaIntegrityService {
    Result check(Actor actor, UUID draftId, long expectedVersion);

    Result checkHistorical(Actor actor, UUID draftId, long expectedVersion);
}
