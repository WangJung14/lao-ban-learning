package com.laoban.learning.infrastructure.json;

import com.fasterxml.jackson.databind.JsonNode;
import com.laoban.learning.domain.CardPolicyDomainRules;
import com.laoban.learning.domain.CardPolicyDomainRules.Fsrs6PolicyDocument;
import com.laoban.learning.domain.LearningValidationException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** Maps D1 scheduler configuration to the existing typed Sprint 1 policy, without publishing it. */
final class D1PolicyMapping {
    private D1PolicyMapping() {}

    static Fsrs6PolicyDocument toDomain(JsonNode policy) {
        JsonNode config = policy.path("config");
        try {
            if (!"ts-fsrs".equals(policy.path("library").asText())
                    || !"5.4.2".equals(policy.path("libraryVersion").asText())
                    || !CardPolicyDomainRules.APPROVED_ALGORITHM.equals(
                            policy.path("model").asText())
                    || !config.path("enableFuzz").isBoolean()
                    || config.path("enableFuzz").asBoolean()
                    || !config.path("enableShortTerm").isBoolean()
                    || !config.path("maximumInterval").isIntegralNumber()
                    || !config.path("maximumInterval").canConvertToInt()
                    || !config.path("weights").isArray()
                    || decimal(config.path("requestRetention"))
                                    .compareTo(CardPolicyDomainRules.APPROVED_TARGET_RETENTION)
                            != 0)
                throw invalid();
            var weights = new ArrayList<BigDecimal>();
            for (JsonNode weight : config.path("weights")) weights.add(decimal(weight));
            String weightsDigest = D1CanonicalJson.digest(config.path("weights"));
            if (!weightsDigest.equals(policy.path("weightsDigest").asText())
                    || !D1CanonicalJson.digest(config)
                            .equals(policy.path("configDigest").asText()))
                throw invalid();
            var doc =
                    new Fsrs6PolicyDocument(
                            policy.path("model").asText(),
                            weightsDigest,
                            List.copyOf(weights),
                            false,
                            config.path("enableShortTerm").asBoolean(),
                            minutes(config.path("learningSteps")),
                            minutes(config.path("relearningSteps")),
                            config.path("maximumInterval").intValue(),
                            CardPolicyDomainRules.APPROVED_DAY_BOUNDARY);
            CardPolicyDomainRules.validatePolicyDocument(doc);
            return doc;
        } catch (NumberFormatException e) {
            throw invalid();
        }
    }

    private static BigDecimal decimal(JsonNode value) {
        if (!value.isTextual() || !value.asText().matches("(0|[1-9][0-9]*)(\\.[0-9]{1,8})?")
                || value.asText().length() > 24) throw invalid();
        return new BigDecimal(value.asText());
    }

    private static List<Integer> minutes(JsonNode values) {
        if (!values.isArray()) throw invalid();
        var result = new ArrayList<Integer>();
        for (JsonNode value : values) {
            String step = value.asText();
            if (!value.isTextual() || !step.matches("[1-9][0-9]{0,3}m")) throw invalid();
            result.add(Integer.parseInt(step.substring(0, step.length() - 1)));
        }
        return List.copyOf(result);
    }

    private static LearningValidationException invalid() {
        return new LearningValidationException("POLICY_CONFIG", "Invalid D1 scheduler policy");
    }
}
