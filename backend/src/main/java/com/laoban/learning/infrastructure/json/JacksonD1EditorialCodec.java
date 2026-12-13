package com.laoban.learning.infrastructure.json;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.laoban.learning.application.port.out.D1EditorialCodec;
import com.laoban.learning.domain.AuthoringDraft;
import com.laoban.learning.domain.D1Authoring;
import com.laoban.learning.domain.D1Editorial;
import com.laoban.learning.domain.LearningValidationException;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

@Component
@Profile("test")
@ConditionalOnProperty(name = "learning.authoring.d1.enabled", havingValue = "true")
public class JacksonD1EditorialCodec implements D1EditorialCodec {
    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private final D1AuthoringSchemas schemas = new D1AuthoringSchemas();

    @Override
    public D1Editorial.ReviewCommand review(byte[] raw) {
        JsonNode n = D1CanonicalJson.parse(raw);
        schemas.require("ReviewV2", n);
        String evidence = n.get("evidenceRef").asText();
        if (evidence.isBlank() || evidence.codePoints().anyMatch(Character::isISOControl))
            throw new LearningValidationException(
                    "INVALID_REQUEST", "Evidence reference is invalid");
        var d = n.get("dependency");
        var item = n.get("item");
        var subject = item.get("subject");
        String kind = item.get("kind").asText();
        JsonNode parent = kind.equals("bundles") ? subject.get("template") : subject;
        return new D1Editorial.ReviewCommand(
                uuid(n.get("requestId")),
                n.get("expectedDraftVersion").asLong(),
                new AuthoringDraft.CatalogPin(
                        uuid(d.get("levelId")),
                        uuid(d.get("releaseId")),
                        d.get("contentDigest").asText()),
                n.get("contextDigest").asText(),
                kind,
                D1CanonicalJson.canonical(subject),
                D1CanonicalJson.digest(item),
                uuid(parent.get("id")),
                revision(parent),
                n.get("bodyDigest").asText(),
                n.get("result").asText(),
                evidence,
                D1CanonicalJson.digest(n));
    }

    @Override
    public D1Editorial.ValidateCommand validate(byte[] raw) {
        JsonNode n = D1CanonicalJson.parse(raw);
        schemas.require("ValidateV2", n);
        return new D1Editorial.ValidateCommand(
                uuid(n.get("requestId")),
                n.get("expectedDraftVersion").asLong(),
                n.get("expectedActiveReleaseId").isNull()
                        ? null
                        : uuid(n.get("expectedActiveReleaseId")),
                D1CanonicalJson.digest(n));
    }

    @Override
    public List<D1Editorial.Subject> subjects(D1Authoring.Item item) {
        JsonNode body = body(item);
        var result = new ArrayList<D1Editorial.Subject>();
        if (item.collection() == D1Authoring.Collection.templates) {
            var seen = new HashSet<String>();
            for (JsonNode bundle : body.get("bundles")) {
                ObjectNode ref = JSON.objectNode();
                ref.set("template", body.get("ref"));
                ref.set("bundle", bundle.get("ref"));
                var subject = subject("bundles", ref, bundle, item, true);
                if (!seen.add(bundle.get("ref").get("id").asText()))
                    throw new LearningValidationException(
                            "INVALID_CONTENT", "Duplicate bundle identity");
                result.add(subject);
            }
        }
        result.add(
                subject(
                        item.collection().name(),
                        body.get(
                                item.collection() == D1Authoring.Collection.compatibility
                                        ? "card"
                                        : "ref"),
                        body,
                        item,
                        item.collection() != D1Authoring.Collection.templates));
        return List.copyOf(result);
    }

    @Override
    public D1Editorial.Subject templateSubject(
            D1Authoring.Item item, List<D1Editorial.View> bundles) {
        ObjectNode body = (ObjectNode) body(item);
        boolean ready =
                bundles.size() == body.get("bundles").size()
                        && bundles.stream().allMatch(v -> v.state().equals("APPROVED"));
        if (ready) {
            for (int i = 0; i < bundles.size(); i++) {
                D1Editorial.View view = bundles.get(i);
                ObjectNode bundle = (ObjectNode) body.get("bundles").get(i);
                bundle.putObject("review")
                        .put("reviewId", view.reviewId().toString())
                        .put("reviewDigest", view.reviewDigest());
            }
        }
        // Trusted D1 audio attestation producer is not yet implemented.
        boolean audio = body.path("cue").path("kind").asText().equals("AUDIO");
        return subject("templates", body.get("ref"), body, item, ready && !audio);
    }

    private D1Editorial.Subject subject(
            String kind, JsonNode ref, JsonNode body, D1Authoring.Item item, boolean allowed) {
        ObjectNode envelope = JSON.objectNode().put("kind", kind);
        envelope.set("subject", ref);
        return new D1Editorial.Subject(
                kind,
                D1CanonicalJson.canonical(ref),
                D1CanonicalJson.digest(envelope),
                D1CanonicalJson.digest(body),
                item.ref().id(),
                item.ref().revision(),
                allowed);
    }

    @Override
    public String reviewDigest(
            AuthoringDraft.Snapshot draft,
            String context,
            D1Editorial.Subject subject,
            UUID reviewId,
            UUID reviewer,
            String decision) {
        ObjectNode payload =
                JSON.objectNode()
                        .put("purpose", "LEARNING_ITEM_REVIEW_V2_CANDIDATE")
                        .put("draftId", draft.id().toString())
                        .put("draftVersion", draft.version());
        payload.set("dependency", dependency(draft));
        payload.put("contextDigest", context)
                .put("kind", subject.kind())
                .put("bodyDigest", subject.bodyDigest());
        payload.set(
                "subject",
                D1CanonicalJson.parse(subject.canonicalSubject().getBytes(StandardCharsets.UTF_8)));
        ObjectNode ledger =
                JSON.objectNode()
                        .put("reviewId", reviewId.toString())
                        .put("reviewerId", reviewer.toString())
                        .put("decision", decision)
                        .put("active", true);
        ledger.set("payload", payload);
        return D1CanonicalJson.digest(ledger);
    }

    @Override
    public String diagnostic(
            AuthoringDraft.Snapshot draft, String contextJson, List<D1Authoring.Item> items) {
        JsonNode trusted;
        try { trusted = new com.fasterxml.jackson.databind.ObjectMapper().readTree(contextJson); }
        catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalStateException("Invalid catalog context",e); }
        String context=D1PublicationDigests.contextDigest(trusted);
        ObjectNode definitions = JSON.objectNode().put("schemaVersion", 2);
        definitions.set("dependency", dependency(draft));
        for (var collection : D1Authoring.Collection.values())
            definitions.putArray(collection.name());
        for (var item : items)
            ((com.fasterxml.jackson.databind.node.ArrayNode)
                            definitions.get(item.collection().name()))
                    .add(body(item));
        ObjectNode digestPayload = JSON.objectNode().put("purpose", "LEARNING_DRAFT_V2_CANDIDATE");
        digestPayload.set("definitions", definitions);
        digestPayload.put("contextDigest", context);
        ObjectNode report =
                JSON.objectNode()
                        .put("valid", false)
                        .put("contentDigest", D1CanonicalJson.digest(digestPayload))
                        .put("draftVersion", draft.version())
                        .put("contextDigest", context);
        report.set("dependency", dependency(draft));
        report.putNull("validationReportDigest").putNull("reviewSetDigest").putNull("rightsDigest");
        report.putObject("policyVersions")
                .put("normalization", "UNRESOLVED")
                .put("quiz", "UNRESOLVED")
                .put("generator", "UNRESOLVED")
                .put("scheduler", "UNRESOLVED");
        var issues = new D1Closure.Issues();
        // Keep structural/semantic failures visible even while release authority is incomplete.
        D1Closure.validate(definitions,trusted,issues);
        issues.add("AUTHOR_MATERIALIZATION_UNRESOLVED","definitions",
                "Author bodies are not yet reconciled with authoritative Sprint 1 definitions.");
        issues.add("AUDIO_ATTESTATION_UNRESOLVED","context",
                "Trusted reading attestation producer is not available.");
        issues.add("PUBLICATION_AUTHORITY_UNRESOLVED","rights",
                "Formal rights and validation approval are not established.");
        issues.attach(report);
        schemas.require("ValidationV2", report);
        return D1CanonicalJson.canonical(report);
    }

    private static ObjectNode dependency(AuthoringDraft.Snapshot draft) {
        return JSON.objectNode()
                .put("levelId", draft.dependency().levelId().toString())
                .put("releaseId", draft.dependency().releaseId().toString())
                .put("contentDigest", draft.dependency().contentDigest());
    }

    private static JsonNode body(D1Authoring.Item item) {
        JsonNode body =
                D1CanonicalJson.parseStored(item.canonicalBody().getBytes(StandardCharsets.UTF_8));
        if (!D1CanonicalJson.digest(body).equals(item.bodyDigest()))
            throw new LearningValidationException(
                    "INVALID_CONTENT", "Persisted item digest mismatch");
        return body;
    }

    private static UUID uuid(JsonNode n) {
        return UUID.fromString(n.asText());
    }

    private static long revision(JsonNode n) {
        return n.has("semanticVersion")
                ? n.get("semanticVersion").asLong()
                : n.get("revision").asLong();
    }
}
