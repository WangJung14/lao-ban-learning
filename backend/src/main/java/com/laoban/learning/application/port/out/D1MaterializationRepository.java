package com.laoban.learning.application.port.out;

import com.laoban.learning.domain.AuthoringDraft.Snapshot;
import com.laoban.learning.domain.D1Materialization.Plan;
import com.laoban.learning.domain.D1Materialization.Receipt;

import java.util.UUID;

public interface D1MaterializationRepository {
    Receipt write(Snapshot draft, UUID actor, Plan plan);
}
