package com.laoban.learning.application.port.out;

import com.laoban.learning.domain.AuthoringDraft.Snapshot;
import com.laoban.learning.domain.D1MediaEvidence;

public interface D1MediaEvidenceRepository {
    D1MediaEvidence.Snapshot capture(Snapshot draft);
}
