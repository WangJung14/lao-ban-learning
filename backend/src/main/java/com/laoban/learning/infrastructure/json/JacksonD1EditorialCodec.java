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
            D1Authoring.Item item, List<D1Editorial.View> bundles, String contextJson) {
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
        var cue = body.path("cue");
        boolean audio = cue.path("kind").asText().equals("AUDIO");
        boolean attested = !audio;
        if (audio) {
            String asset = D1CanonicalJson.canonical(cue.path("asset"));
            int matches = 0;
            for (JsonNode current : context(contextJson).path("attestations"))
                if (asset.equals(D1CanonicalJson.canonical(current))) matches++;
            attested =
                    matches == 1
                            && cue.path("asset").path("reading").equals(body.path("reading"))
                            && cue.path("asset").path("context").equals(cue.path("context"));
        }
        return subject("templates", body.get("ref"), body, item, ready && attested);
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
    public String contextDigest(String contextJson) {
        return D1PublicationDigests.contextDigest(context(contextJson));
    }

    private static JsonNode context(String contextJson) {
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().readTree(contextJson);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Invalid catalog context", e);
        }
    }

    @Override
    public D1Editorial.RightsCommand rights(byte[] raw) {
        JsonNode n = D1CanonicalJson.parse(raw);
        schemas.require("DraftRightsV2", n);
        String evidence = n.get("evidenceRef").asText();
        if (evidence.isBlank() || evidence.codePoints().anyMatch(Character::isISOControl))
            throw new LearningValidationException(
                    "INVALID_REQUEST", "Evidence reference is invalid");
        return new D1Editorial.RightsCommand(
                uuid(n.get("requestId")),
                n.get("expectedDraftVersion").asLong(),
                n.get("contentDigest").asText(),
                n.get("expectedDecisionId").isNull() ? null : uuid(n.get("expectedDecisionId")),
                n.get("status").asText(),
                n.get("offlineAllowed").asBoolean(),
                evidence,
                D1CanonicalJson.digest(n));
    }

    private record ReviewedGraph(ObjectNode definitions, D1Editorial.DraftPins pins) {}

    private ReviewedGraph graph(
            AuthoringDraft.Snapshot draft,
            JsonNode trusted,
            List<D1Editorial.ItemReviews> items,
            D1Closure.Issues issues) {
        String context = D1PublicationDigests.contextDigest(trusted);
        ObjectNode definitions = JSON.objectNode().put("schemaVersion", 2);
        definitions.set("dependency", dependency(draft));
        for (var collection : D1Authoring.Collection.values())
            definitions.putArray(collection.name());

        // Build the exact reviewed graph without accepting any client review references.
        var receipts = new java.util.TreeMap<String, String>();
        boolean complete = !items.isEmpty();
        for (var entry : items) {
            var item = entry.item();
            ObjectNode row = (ObjectNode) body(item);
            var views = entry.views();
            int expected =
                    1
                            + (item.collection() == D1Authoring.Collection.templates
                                    ? row.path("bundles").size()
                                    : 0);
            if (views.size() != expected)
                throw new IllegalStateException("Incomplete server review projection");
            for (int i = 0; i < views.size(); i++) {
                var view = views.get(i);
                boolean approved =
                        "APPROVED".equals(view.state())
                                && view.reviewId() != null
                                && view.reviewDigest() != null;
                if (!approved) {
                    complete = false;
                    issues.add(
                            "REVIEW_" + view.state(),
                            view.subject().kind() + ":" + view.subject().parentId(),
                            "Current approved editorial evidence is required for exact subject");
                    continue;
                }
                if (receipts.putIfAbsent(view.reviewId().toString(), view.reviewDigest()) != null) {
                    complete = false;
                    issues.add(
                            "DUPLICATE_REVIEW_ID",
                            view.reviewId().toString(),
                            "Review ID reused across subjects");
                    continue;
                }
                ObjectNode subject =
                        i == views.size() - 1 ? row : (ObjectNode) row.path("bundles").get(i);
                subject.putObject("review")
                        .put("reviewId", view.reviewId().toString())
                        .put("reviewDigest", view.reviewDigest());
            }
            ((com.fasterxml.jackson.databind.node.ArrayNode)
                            definitions.get(item.collection().name()))
                    .add(row);
        }
        String reviewSetDigest = null;
        if (complete) {
            ObjectNode payload =
                    JSON.objectNode().put("purpose", "LEARNING_REVIEW_SET_V2_CANDIDATE");
            var refs = payload.putArray("receipts");
            receipts.forEach(
                    (id, digest) ->
                            refs.addObject().put("reviewId", id).put("reviewDigest", digest));
            reviewSetDigest = D1CanonicalJson.digest(payload);
        }
        if (!complete) {
            // Preserve the prior diagnostic contract for incomplete graphs: no partial review set
            // is treated as a reviewed release digest.
            for (var collection : D1Authoring.Collection.values()) {
                for (JsonNode item : definitions.path(collection.name())) {
                    ((ObjectNode) item).remove("review");
                    if (collection == D1Authoring.Collection.templates)
                        for (JsonNode bundle : item.path("bundles"))
                            ((ObjectNode) bundle).remove("review");
                }
            }
        }

        return new ReviewedGraph(
                definitions,
                new D1Editorial.DraftPins(
                        D1PublicationDigests.draftContentDigest(definitions, trusted),
                        context,
                        reviewSetDigest));
    }

    @Override
    public D1Editorial.DraftPins reviewedPins(
            AuthoringDraft.Snapshot draft,
            String contextJson,
            List<D1Editorial.ItemReviews> items) {
        return graph(draft, context(contextJson), items, new D1Closure.Issues()).pins();
    }

    @Override
    public com.laoban.learning.domain.D1Materialization.Plan materialization(
            AuthoringDraft.Snapshot draft,
            String contextJson,
            List<D1Editorial.ItemReviews> items) {
        JsonNode trusted = context(contextJson);
        var issues = new D1Closure.Issues();
        var graph = graph(draft, trusted, items, issues);
        D1Closure.validate(graph.definitions(), trusted, issues);
        AuthoringDraft.require(
                issues.empty() && graph.pins().fullyReviewed(),
                "INVALID_CONTENT",
                "Complete current reviewed semantic graph required");
        AuthoringDraft.require(
                graph.definitions().path("compatibility").isEmpty(),
                "INVALID_CONTENT",
                "Prior release compatibility history is not supported yet");
        return new com.laoban.learning.domain.D1Materialization.Plan(
                graph.pins(), D1CanonicalJson.canonical(graph.definitions()));
    }

    @Override
    public String diagnostic(
            AuthoringDraft.Snapshot draft,
            String contextJson,
            List<D1Editorial.ItemReviews> items,
            com.laoban.learning.domain.D1MediaEvidence.Result media,
            D1Editorial.RightsDecision rights) {
        JsonNode trusted = context(contextJson);
        var issues = new D1Closure.Issues();
        var graph = graph(draft, trusted, items, issues);
        String context = graph.pins().contextDigest();
        D1Closure.validate(graph.definitions(), trusted, issues);
        D1MaterializationProjection.diagnose(graph.definitions(), trusted, issues);
        ObjectNode report =
                JSON.objectNode()
                        .put("valid", false)
                        .put("contentDigest", graph.pins().contentDigest())
                        .put("draftVersion", draft.version())
                        .put("contextDigest", context);
        report.set("dependency", dependency(draft));
        report.putNull("validationReportDigest").putNull("rightsDigest");
        if (graph.pins().reviewSetDigest() == null) report.putNull("reviewSetDigest");
        else report.put("reviewSetDigest", graph.pins().reviewSetDigest());
        report.putObject("policyVersions")
                .put("normalization", "UNRESOLVED")
                .put("quiz", "UNRESOLVED")
                .put("generator", "UNRESOLVED")
                .put("scheduler", "UNRESOLVED");
        issues.add(
                "AUTHOR_MATERIALIZATION_UNRESOLVED",
                "definitions",
                "Author bodies are not yet reconciled with authoritative Sprint 1 definitions.");
        // Missing exact trusted audio evidence is reported by semantic closure above.
        issues.add(
                "PUBLICATION_AUTHORITY_UNRESOLVED",
                "rights",
                "Formal rights and validation approval are not established.");
        if (rights == null) {
            issues.add("LEARNING_RIGHTS_MISSING", "rights", "No current draft rights decision");
        } else if (rights.version() != draft.version()
                || !rights.pins().equals(graph.pins())
                || !rights.actorCurrent()) {
            issues.add(
                    "LEARNING_RIGHTS_STALE",
                    rights.id().toString(),
                    "Draft rights evidence is no longer current");
        } else if (!rights.status().equals("CLEARED") || !rights.offlineAllowed()) {
            issues.add(
                    "LEARNING_RIGHTS_RESTRICTED",
                    rights.id().toString(),
                    "Learning content is not cleared for offline use");
        }
        for (var issue : media.issues()) {
            issues.add(
                    issue.code(),
                    issue.assetId() == null ? "catalog" : issue.assetId().toString(),
                    "Physical media or current catalog rights check failed");
        }
        issues.additional(media.totalIssues() - media.issues().size());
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
