package com.laoban.learning.application.port.in;

import com.laoban.learning.application.model.QuizRubricDtos.AddRubricRevisionCommand;
import com.laoban.learning.application.model.QuizRubricDtos.CreateQuizTemplateCommand;
import com.laoban.learning.application.model.QuizRubricDtos.CreateRubricCommand;
import com.laoban.learning.application.model.QuizRubricDtos.QuizTemplateView;
import com.laoban.learning.application.model.QuizRubricDtos.RubricRevisionView;

import java.util.Optional;
import java.util.UUID;

/** 09K.02 input port: typed rubric revisions and M1 quiz template persistence. */
public interface QuizRubricService {
    RubricRevisionView createRubric(CreateRubricCommand command);

    RubricRevisionView addRubricRevision(AddRubricRevisionCommand command);

    QuizTemplateView createTemplateRevision(CreateQuizTemplateCommand command);

    Optional<RubricRevisionView> findRubricRevision(UUID rubricId, int revisionNo);

    Optional<QuizTemplateView> findTemplateRevision(UUID templateId, int revisionNo);
}
