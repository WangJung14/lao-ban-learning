package com.laoban.learning.application.port.in;

import com.laoban.learning.domain.AuthoringDraft.Actor;
import com.laoban.learning.domain.AuthoringDraft.Apply;
import com.laoban.learning.domain.AuthoringDraft.Create;
import com.laoban.learning.domain.AuthoringDraft.Diagnostic;
import com.laoban.learning.domain.AuthoringDraft.Mutation;
import com.laoban.learning.domain.AuthoringDraft.Snapshot;
import com.laoban.learning.domain.AuthoringDraft.WordBinding;

import java.util.List;
import java.util.UUID;

/** Experimental internal API; no HTTP routes or publication authorization. */
public interface LearningAuthoringDraftService {
    Mutation create(Actor actor, Create command);

    Mutation apply(Actor actor, Apply command);

    Snapshot get(Actor actor, UUID draftId);

    List<WordBinding> list(
            Actor actor, UUID draftId, long expectedVersion, UUID afterWord, int limit);

    Diagnostic diagnose(Actor actor, UUID draftId, long expectedVersion);
}
