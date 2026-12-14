package com.laoban.learning.application.port.out;

import com.laoban.learning.domain.AuthoringDraft.Snapshot;
import com.laoban.learning.domain.D1CandidateValidation.Payload;
import com.laoban.learning.domain.D1CandidateValidation.Report;
import com.laoban.learning.domain.D1Editorial.RightsDecision;
import com.laoban.learning.domain.D1Materialization.Plan;
import com.laoban.learning.domain.D1MediaEvidence;

import java.util.UUID;

public interface D1CandidateValidationCodec {
    Payload report(Snapshot draft, Plan plan, D1MediaEvidence.Result media, RightsDecision rights);

    String approve(Report report, UUID decisionId, UUID reviewer);
}
