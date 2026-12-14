package com.laoban.learning.infrastructure.json;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.laoban.learning.domain.AuthoringDraft.CatalogPin;
import com.laoban.learning.domain.D1Authoring;
import com.laoban.learning.domain.LearningValidationException;

import java.util.UUID;

/** Exact R1 research formulas. Inputs must come from independently verified server ledgers. */
public final class D1PublicationDigests {
    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    private D1PublicationDigests() {}

    public record Binding(
            UUID draftId, long draftVersion, CatalogPin dependency, String contextDigest) {}

    public record Policies(String normalization, String quiz, String generator, String scheduler) {}

    public record Rights(
            UUID learningReleaseId,
            String contentDigest,
            UUID decisionId,
            String status,
            boolean offlineAllowed) {}

    public record Pins(
            UUID learningReleaseId,
            String contentDigest,
            String reviewSetDigest,
            Policies policyVersions,
            String catalogRightsDigest,
            Rights learningRights) {}

    public record Approval(
            UUID decisionId,
            UUID reviewerId,
            String result,
            boolean active,
            String validationReportDigest) {}

    public record Digests(
            String reportDigest,
            String validationDigest,
            String rightsDigest,
            String learningRightsDigest,
            String policyDigest) {}

    public static JsonNode policyPayload(Policies p) {
        if (p == null) throw invalid("POLICY_PIN");
        ObjectNode versions = JSON.objectNode();
        versions.put("normalization", version(p.normalization()));
        versions.put("quiz", version(p.quiz()));
        versions.put("generator", version(p.generator()));
        versions.put("scheduler", version(p.scheduler()));
        ObjectNode result = JSON.objectNode();
        result.put("purpose", "LEARNING_POLICY_V2_R1");
        result.set("policyVersions", versions);
        return result;
    }

    public static JsonNode learningRightsPayload(Rights r) {
        if (r == null || !"CLEARED".equals(r.status()) || !r.offlineAllowed())
            throw invalid("RIGHTS_PIN");
        ObjectNode result = JSON.objectNode();
        result.put("purpose", "LEARNING_RIGHTS_V2_R1");
        result.put("learningReleaseId", id(r.learningReleaseId()));
        result.put("contentDigest", hash(r.contentDigest()));
        result.put("decisionId", id(r.decisionId()));
        result.put("status", r.status());
        result.put("offlineAllowed", true);
        return result;
    }

    public static JsonNode rightsPair(String catalog, String companion) {
        return JSON.objectNode().put("catalog", hash(catalog)).put("companion", hash(companion));
    }

    public static JsonNode reportPayload(Binding b, Pins pins) {
        if (b == null
                || pins == null
                || b.dependency() == null
                || b.draftVersion() < 1
                || b.draftVersion() > D1Authoring.MAX_REVISION
                || pins.learningRights() == null
                || pins.learningReleaseId() == null
                || !pins.learningReleaseId().equals(pins.learningRights().learningReleaseId())
                || pins.contentDigest() == null
                || !pins.contentDigest().equals(pins.learningRights().contentDigest()))
            throw invalid("REPORT_BINDING");
        JsonNode policy = policyPayload(pins.policyVersions());
        String companion = D1CanonicalJson.digest(learningRightsPayload(pins.learningRights()));
        ObjectNode report = JSON.objectNode();
        report.put("purpose", "LEARNING_VALIDATION_REPORT_V2_R1");
        report.put("draftId", id(b.draftId()));
        report.put("draftVersion", b.draftVersion());
        report.putObject("dependency")
                .put("levelId", id(b.dependency().levelId()))
                .put("releaseId", id(b.dependency().releaseId()))
                .put("contentDigest", hash(b.dependency().contentDigest()));
        report.put("contextDigest", hash(b.contextDigest()));
        report.put("learningReleaseId", id(pins.learningReleaseId()));
        report.put("contentDigest", hash(pins.contentDigest()));
        report.put("reviewSetDigest", hash(pins.reviewSetDigest()));
        report.set("policyVersions", policy.get("policyVersions"));
        report.put("policyDigest", D1CanonicalJson.digest(policy));
        report.put("catalogRightsDigest", hash(pins.catalogRightsDigest()));
        report.put("learningRightsDigest", companion);
        report.put(
                "rightsDigest",
                D1CanonicalJson.digest(rightsPair(pins.catalogRightsDigest(), companion)));
        return report;
    }

    public static JsonNode approvalPayload(String reportDigest, Approval a, UUID editor) {
        if (a == null
                || editor == null
                || a.reviewerId() == null
                || editor.equals(a.reviewerId())
                || !a.active()
                || !"APPROVED".equals(a.result())
                || !hash(reportDigest).equals(a.validationReportDigest()))
            throw invalid("VALIDATION_STALE");
        return JSON.objectNode()
                .put("purpose", "LEARNING_VALIDATION_APPROVAL_V2_R1")
                .put("decisionId", id(a.decisionId()))
                .put("reviewerId", id(a.reviewerId()))
                .put("result", "APPROVED")
                .put("active", true)
                .put("validationReportDigest", reportDigest);
    }

    public static Digests publication(Binding b, Pins pins, Approval a, UUID editor) {
        JsonNode report = reportPayload(b, pins);
        String reportDigest = D1CanonicalJson.digest(report);
        String approvalDigest = D1CanonicalJson.digest(approvalPayload(reportDigest, a, editor));
        return new Digests(
                reportDigest,
                approvalDigest,
                report.get("rightsDigest").asText(),
                report.get("learningRightsDigest").asText(),
                report.get("policyDigest").asText());
    }

    public static String contextDigest(JsonNode trustedContext) {
        ObjectNode payload = JSON.objectNode().put("purpose", "CATALOG_CONTEXT_V2_CANDIDATE");
        payload.set("context", trustedContext);
        return D1CanonicalJson.digest(payload);
    }

    public static String draftContentDigest(JsonNode reviewedDefinitions, JsonNode trustedContext) {
        ObjectNode payload = JSON.objectNode().put("purpose", "LEARNING_DRAFT_V2_CANDIDATE");
        payload.set("definitions", reviewedDefinitions);
        payload.put("contextDigest", contextDigest(trustedContext));
        return D1CanonicalJson.digest(payload);
    }

    private static String hash(String s) {
        if (s == null || !s.matches("[0-9a-f]{64}")) throw invalid("DIGEST_PIN");
        return s;
    }

    private static String version(String s) {
        if (s == null || !s.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,79}")) throw invalid("POLICY_PIN");
        return s;
    }

    private static String id(UUID value) {
        if (value == null) throw invalid("IDENTITY_PIN");
        return value.toString();
    }

    private static LearningValidationException invalid(String code) {
        return new LearningValidationException(code, "Invalid D1 publication binding");
    }
}
