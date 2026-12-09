package com.laoban.learning.application.port.in;

import com.laoban.learning.application.model.LearningTargetDtos.AddTargetRevisionCommand;
import com.laoban.learning.application.model.LearningTargetDtos.CreateTargetCommand;
import com.laoban.learning.application.model.LearningTargetDtos.TargetRevisionView;

import java.util.Optional;
import java.util.UUID;

/** 09E.02 input port: lexical target identity and immutable target revision management. */
public interface LearningTargetService {
    TargetRevisionView createTarget(CreateTargetCommand command);

    TargetRevisionView addRevision(AddTargetRevisionCommand command);

    Optional<TargetRevisionView> findRevision(UUID targetId, int revisionNo);
}
