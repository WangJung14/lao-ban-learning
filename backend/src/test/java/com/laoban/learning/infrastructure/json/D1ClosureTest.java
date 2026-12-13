package com.laoban.learning.infrastructure.json;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;

class D1ClosureTest {
    private final ObjectMapper json = new ObjectMapper();

    private ObjectNode definitions() {
        var c = json.createObjectNode();
        c.putObject("dependency");
        for (String k :
                new String[] {
                    "targets",
                    "readings",
                    "rubrics",
                    "templates",
                    "cards",
                    "policies",
                    "compatibility"
                }) c.putArray(k);
        return c;
    }

    @Test
    void missingTargetAndOccurrenceAreReportedFromCatalog() {
        var c = definitions();
        var ctx = json.createObjectNode();
        ctx.putObject("dependency");
        ctx.putArray("words").addObject().put("id", "w").put("revision", 1).put("hanzi", "你");
        ctx.putArray("occurrences");
        ctx.putArray("assets");
        ctx.putArray("attestations");
        var issues = new D1Closure.Issues();
        D1Closure.validate(c, ctx, issues);
        var result = json.createObjectNode();
        issues.attach(result);
        assertThat(result.path("totalIssues").asLong()).isEqualTo(2);
        assertThat(result.path("issues").toString()).contains("TARGET_MISSING", "CONTEXT_CLOSURE");
        assertThat(result.path("truncated").asBoolean()).isFalse();
    }

    private JsonNode fixture() throws Exception {
        try (var in = getClass().getResourceAsStream("/learning/d1-closure-fixture.json")) {
            var fixture = json.readTree(in);
            var policy = (ObjectNode) fixture.path("input").path("policies").get(0);
            policy.put("configDigest", D1CanonicalJson.digest(policy.path("config")));
            policy.put(
                    "weightsDigest", D1CanonicalJson.digest(policy.path("config").path("weights")));
            return fixture;
        }
    }

    private ObjectNode diagnostics(JsonNode fixture) {
        var issues = new D1Closure.Issues();
        D1Closure.validate(fixture.path("input"), fixture.path("context"), issues);
        var report = json.createObjectNode();
        issues.attach(report);
        return report;
    }

    @Test
    void completeSyntheticGraphAndNegativeMutations() throws Exception {
        var source = fixture();
        assertThat(diagnostics(source).path("totalIssues").asLong())
                .as("semantic closure only")
                .isZero();

        var wrongRevision = fixture();
        ((ObjectNode) wrongRevision.path("input").path("targets").get(0).path("word"))
                .put("revision", 2);
        assertThat(diagnostics(wrongRevision).path("issues").toString()).contains("TARGET_CLOSURE");

        var wrongKind = fixture();
        var rubric = (ObjectNode) wrongKind.path("input").path("rubrics").get(2);
        rubric.putArray("accepted").addObject().put("kind", "MEANING").put("value", "wrong");
        assertThat(diagnostics(wrongKind).path("issues").toString())
                .contains("ANSWER_KIND_OR_DUPLICATE", "ANSWER_TARGET_MISMATCH");

        var wrongOption = fixture();
        ((ObjectNode)
                        wrongOption
                                .path("input")
                                .path("templates")
                                .get(0)
                                .path("bundles")
                                .get(0)
                                .path("options")
                                .get(1))
                .put("judgment", "CORRECT");
        assertThat(diagnostics(wrongOption).path("issues").toString())
                .contains("RUBRIC_OPTION_MISMATCH", "OPTION_CORRECT_COUNT");

        var noAttestation = fixture();
        ((com.fasterxml.jackson.databind.node.ArrayNode)
                        noAttestation.path("context").path("attestations"))
                .removeAll();
        assertThat(diagnostics(noAttestation).path("issues").toString())
                .contains("ATTESTATION_PIN");

        var wrongAlignment = fixture();
        ((ObjectNode) wrongAlignment.path("input").path("readings").get(0).path("alignment").get(0))
                .putArray("positions")
                .add(1);
        assertThat(diagnostics(wrongAlignment).path("issues").toString())
                .contains("READING_ALIGNMENT");

        var missingQuiz = fixture();
        ((com.fasterxml.jackson.databind.node.ArrayNode)
                        missingQuiz.path("input").path("templates"))
                .remove(0);
        assertThat(diagnostics(missingQuiz).path("issues").toString()).contains("QUIZ_COVERAGE");
    }

    private void repinPolicy(ObjectNode policy) {
        policy.put("configDigest", D1CanonicalJson.digest(policy.path("config")));
        policy.put("weightsDigest", D1CanonicalJson.digest(policy.path("config").path("weights")));
    }

    @Test
    void schedulerMappingUsesExistingDomainLimitsEvenWithMatchingDigests() throws Exception {
        var source = fixture();
        var policy = (ObjectNode) source.path("input").path("policies").get(0);
        var mapped = D1PolicyMapping.toDomain(policy);
        assertThat(mapped.learningStepsMinutes()).containsExactly(1, 10);
        assertThat(mapped.relearningStepsMinutes()).containsExactly(10);
        assertThat(mapped.weights()).hasSize(21);
        assertThat(mapped.dayBoundaryConvention()).isEqualTo("UTC_CALENDAR_DAY");

        var config = (ObjectNode) policy.path("config");
        config.putArray("learningSteps").add("1441m");
        repinPolicy(policy);
        assertThat(diagnostics(source).path("issues").toString()).contains("POLICY_CONFIG");

        config.putArray("learningSteps").add("1m");
        ((com.fasterxml.jackson.databind.node.ArrayNode) config.path("weights")).set(
                0, json.getNodeFactory().textNode("1001"));
        repinPolicy(policy);
        assertThat(diagnostics(source).path("issues").toString()).contains("POLICY_CONFIG");
    }

    @Test
    void reportCapPreservesTotalAndTruncation() {
        var issues = new D1Closure.Issues();
        for (int i = 0; i < 103; i++) issues.add("TEST", "item" + i, "Synthetic");
        var result = json.createObjectNode();
        issues.attach(result);
        assertThat(result.path("issues").size()).isEqualTo(100);
        assertThat(result.path("totalIssues").asLong()).isEqualTo(103);
        assertThat(result.path("truncated").asBoolean()).isTrue();
    }
}
