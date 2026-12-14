package com.laoban.learning.application.port.out;

import com.laoban.learning.domain.AuthoringDraft.Actor;
import com.laoban.learning.domain.AuthoringDraft.CatalogPin;
import com.laoban.learning.domain.AuthoringDraft.Coverage;
import com.laoban.learning.domain.AuthoringDraft.Create;
import com.laoban.learning.domain.AuthoringDraft.QuizPin;
import com.laoban.learning.domain.AuthoringDraft.Receipt;
import com.laoban.learning.domain.AuthoringDraft.Ref;
import com.laoban.learning.domain.AuthoringDraft.Snapshot;
import com.laoban.learning.domain.AuthoringDraft.WordBinding;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LearningAuthoringDraftRepository {
    boolean lockActiveAdmin(Actor actor);

    boolean isD1Draft(UUID draftId);

    boolean lockCatalog(CatalogPin dependency);

    Optional<Snapshot> find(UUID draftId, boolean lock);

    Optional<Receipt> receipt(UUID actor, String operation, UUID resource, UUID request);

    boolean openDraftExists(UUID levelId);

    void insertDraft(UUID draftId, UUID reservedReleaseId, UUID actor, Create command);

    Optional<Ref> boundCard(UUID draftId, UUID wordId);

    void removeWord(UUID draftId, UUID wordId);

    boolean insertWord(UUID draftId, UUID catalogReleaseId, UUID wordId, Ref card);

    boolean insertQuiz(UUID draftId, UUID wordId, QuizPin quiz);

    boolean advance(UUID draftId, long expectedVersion);

    void record(UUID actor, String operation, UUID resource, UUID request, Receipt receipt);

    void audit(UUID actor, UUID draftId, String action, Long before, long after, String reason);

    List<WordBinding> list(UUID draftId, UUID afterWord, int limit);

    Coverage coverage(UUID draftId, UUID catalogReleaseId);
}
