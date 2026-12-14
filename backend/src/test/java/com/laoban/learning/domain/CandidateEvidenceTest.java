package com.laoban.learning.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.laoban.learning.domain.CandidateEvidence.Activation;
import com.laoban.learning.domain.CandidateEvidence.ActivationAction;
import com.laoban.learning.domain.CandidateEvidence.Active;
import com.laoban.learning.domain.CandidateEvidence.Counts;
import com.laoban.learning.domain.CandidateEvidence.Decision;
import com.laoban.learning.domain.CandidateEvidence.Duty;
import com.laoban.learning.domain.CandidateEvidence.Pin;
import com.laoban.learning.domain.CandidateEvidence.Report;
import com.laoban.learning.domain.CandidateEvidence.Result;
import com.laoban.learning.domain.CandidateEvidence.Snapshot;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

class CandidateEvidenceTest {
    private final UUID draftId = UUID.randomUUID();
    private final AuthoringDraft.CatalogPin catalog =
            new AuthoringDraft.CatalogPin(UUID.randomUUID(), UUID.randomUUID(), "a".repeat(64));

    private AuthoringDraft.Snapshot draft(long version) {
        return new AuthoringDraft.Snapshot(
                draftId, UUID.randomUUID(), catalog, "fixture", version, false);
    }

    @Test
    void pinsAreOrderIndependentAndVersionBound() {
        var a = new Pin("WORD", "one", "a");
        var b = new Pin("QUIZ", "two", "b");
        var pin = CandidateEvidence.pins("content", draft(1), List.of(a, b));
        assertThat(pin).isEqualTo(CandidateEvidence.pins("content", draft(1), List.of(b, a)));
        assertThat(pin).isNotEqualTo(CandidateEvidence.pins("content", draft(2), List.of(a, b)));
        assertThat(pin).isNotEqualTo(CandidateEvidence.pins("rights", draft(1), List.of(a, b)));
        assertThatThrownBy(() -> CandidateEvidence.pins("content", draft(1), List.of(a, a)))
                .isInstanceOf(LearningValidationException.class);
    }

    @Test
    void missingEvidenceOrChangedRightsCannotPass() {
        var good = new Counts(2, 2, 2, 0, 0, 0, true);
        var report =
                new Report(
                        UUID.randomUUID(),
                        new Snapshot(draftId, 1, "content", "rights", good),
                        UUID.randomUUID());
        assertThatThrownBy(
                        () ->
                                CandidateEvidence.requireCurrent(
                                        report,
                                        new Snapshot(draftId, 1, "content", "changed", good)))
                .isInstanceOf(LearningValidationException.class);
        assertThat(new Counts(2, 2, 2, 1, 0, 0, true).databaseChecksPass()).isFalse();
        assertThat(new Counts(2, 2, 2, 0, 1, 0, true).databaseChecksPass()).isFalse();
        assertThat(new Counts(2, 2, 2, 0, 0, 1, true).databaseChecksPass()).isFalse();
        assertThat(new Counts(2, 2, 2, 0, 0, 0, false).databaseChecksPass()).isFalse();
        assertThat(new Counts(0, 0, 0, 0, 0, 0, true).databaseChecksPass()).isFalse();
    }

    @Test
    void activationCasRejectsStalePointerAndInvalidLifecycle() {
        UUID report = UUID.randomUUID(), editorial = UUID.randomUUID(), rights = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        var first =
                new Activation(
                        draftId,
                        UUID.randomUUID(),
                        1,
                        report,
                        editorial,
                        rights,
                        ActivationAction.SIMULATE_PUBLISH,
                        null,
                        0);
        assertThat(CandidateEvidence.nextActivation(first, Active.empty(), false)).isEqualTo(1);
        assertThatThrownBy(
                        () -> CandidateEvidence.nextActivation(first, new Active(other, 1), false))
                .isInstanceOf(LearningValidationException.class);
        assertThatThrownBy(() -> CandidateEvidence.nextActivation(first, Active.empty(), true))
                .isInstanceOf(LearningValidationException.class);
        var rollback =
                new Activation(
                        draftId,
                        UUID.randomUUID(),
                        1,
                        report,
                        editorial,
                        rights,
                        ActivationAction.SIMULATE_ROLLBACK,
                        other,
                        3);
        assertThat(CandidateEvidence.nextActivation(rollback, new Active(other, 3), true))
                .isEqualTo(4);
        assertThatThrownBy(
                        () ->
                                CandidateEvidence.nextActivation(
                                        rollback, new Active(other, 3), false))
                .isInstanceOf(LearningValidationException.class);
        assertThatThrownBy(
                        () ->
                                CandidateEvidence.nextActivation(
                                        rollback, new Active(other, 4), true))
                .isInstanceOf(LearningValidationException.class);
    }

    @Test
    void approvalsMustBeDistinctExactAndPositiveButNeverAuthorizeDistribution() {
        var report =
                new Report(
                        UUID.randomUUID(),
                        new Snapshot(
                                draftId,
                                1,
                                "content",
                                "rights",
                                new Counts(2, 2, 2, 0, 0, 0, true)),
                        UUID.randomUUID());
        UUID reviewer = UUID.randomUUID();
        var editorial =
                new Decision(UUID.randomUUID(), report.id(), Duty.EDITORIAL, reviewer, true, null);
        var sameActor =
                new Decision(UUID.randomUUID(), report.id(), Duty.RIGHTS, reviewer, true, null);
        assertThatThrownBy(() -> CandidateEvidence.requireApprovals(report, editorial, sameActor))
                .isInstanceOf(LearningValidationException.class);
        var wrongReport =
                new Decision(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        Duty.RIGHTS,
                        UUID.randomUUID(),
                        true,
                        null);
        assertThatThrownBy(() -> CandidateEvidence.requireApprovals(report, editorial, wrongReport))
                .isInstanceOf(LearningValidationException.class);
        var rejected =
                new Decision(
                        UUID.randomUUID(),
                        report.id(),
                        Duty.RIGHTS,
                        UUID.randomUUID(),
                        false,
                        null);
        assertThatThrownBy(() -> CandidateEvidence.requireApprovals(report, editorial, rejected))
                .isInstanceOf(LearningValidationException.class);
        var rights =
                new Decision(
                        UUID.randomUUID(), report.id(), Duty.RIGHTS, UUID.randomUUID(), true, null);
        CandidateEvidence.requireApprovals(report, editorial, rights);
        assertThat(new Result(UUID.randomUUID(), false).distributionAuthorized()).isFalse();
    }
}
