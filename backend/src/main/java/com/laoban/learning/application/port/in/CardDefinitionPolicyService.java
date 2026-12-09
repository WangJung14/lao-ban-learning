package com.laoban.learning.application.port.in;

import com.laoban.learning.application.model.CardPolicyDtos.CardVersionView;
import com.laoban.learning.application.model.CardPolicyDtos.CompatibilityDecisionView;
import com.laoban.learning.application.model.CardPolicyDtos.CreateCardDefinitionCommand;
import com.laoban.learning.application.model.CardPolicyDtos.CreateCardSemanticVersionCommand;
import com.laoban.learning.application.model.CardPolicyDtos.CreateReviewPolicyCommand;
import com.laoban.learning.application.model.CardPolicyDtos.RecordEditorialCompatibilityCommand;
import com.laoban.learning.application.model.CardPolicyDtos.ReviewPolicyView;

import java.util.Optional;
import java.util.UUID;

/** 09M.02 input port: card definitions, semantic versions, review policies, and compatibility. */
public interface CardDefinitionPolicyService {
    ReviewPolicyView createReviewPolicy(CreateReviewPolicyCommand command);

    CardVersionView createPrimaryCard(CreateCardDefinitionCommand command);

    CompatibilityDecisionView recordEditorialCompatibility(
            RecordEditorialCompatibilityCommand command);

    CardVersionView createIncompatibleSemanticVersion(CreateCardSemanticVersionCommand command);

    Optional<ReviewPolicyView> findReviewPolicy(UUID policyId, int revisionNo);

    Optional<CardVersionView> findCardVersion(UUID cardId, int semanticVersion);
}
