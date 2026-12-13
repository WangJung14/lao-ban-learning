package com.laoban.learning.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.laoban.learning.domain.AuthoringDraft.Apply;
import com.laoban.learning.domain.AuthoringDraft.Change;
import com.laoban.learning.domain.AuthoringDraft.Coverage;
import com.laoban.learning.domain.AuthoringDraft.Diagnostic;
import com.laoban.learning.domain.AuthoringDraft.Operation;
import com.laoban.learning.domain.AuthoringDraft.QuizKind;
import com.laoban.learning.domain.AuthoringDraft.QuizPin;
import com.laoban.learning.domain.AuthoringDraft.Ref;
import com.laoban.learning.domain.AuthoringDraft.Selection;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

class AuthoringDraftTest {
    @Test
    void digestBindsVersionAndExactCardRevision() {
        UUID draft = UUID.randomUUID();
        UUID request = UUID.randomUUID();
        UUID word = UUID.randomUUID();
        UUID card = UUID.randomUUID();
        var first =
                new Change(word, Operation.ADD, null, new Selection(new Ref(card, 1), List.of()));
        var second =
                new Change(word, Operation.ADD, null, new Selection(new Ref(card, 2), List.of()));
        var a = new Apply(draft, request, 1, List.of(first));
        assertThat(a.requestDigest())
                .isEqualTo(new Apply(draft, request, 1, List.of(first)).requestDigest());
        assertThat(a.requestDigest())
                .isNotEqualTo(new Apply(draft, request, 2, List.of(first)).requestDigest());
        assertThat(a.requestDigest())
                .isNotEqualTo(new Apply(draft, request, 1, List.of(second)).requestDigest());
    }

    @Test
    void rejectsDuplicateWordCommandsAndQuizKinds() {
        var ref = new Ref(UUID.randomUUID(), 1);
        var change =
                new Change(UUID.randomUUID(), Operation.ADD, null, new Selection(ref, List.of()));
        assertThatThrownBy(
                        () ->
                                new Apply(
                                        UUID.randomUUID(),
                                        UUID.randomUUID(),
                                        1,
                                        List.of(change, change)))
                .isInstanceOf(LearningValidationException.class);
        var quiz = new QuizPin(QuizKind.HANZI_TO_MEANING, ref);
        assertThatThrownBy(() -> new Selection(ref, List.of(quiz, quiz)))
                .isInstanceOf(LearningValidationException.class);
        assertThatThrownBy(() -> new Change(UUID.randomUUID(), Operation.REMOVE, null, null))
                .isInstanceOf(LearningValidationException.class);
    }

    @Test
    void structuralCoverageDoesNotAuthorizePublication() {
        var complete = new Diagnostic(UUID.randomUUID(), 1, new Coverage(504, 504, 504));
        assertThat(complete.coverage().structurallyComplete()).isTrue();
        assertThat(complete.publicationEligible()).isFalse();
        assertThat(new Coverage(0, 0, 0).structurallyComplete()).isFalse();
        assertThat(new Coverage(504, 503, 503).structurallyComplete()).isFalse();
    }
}
