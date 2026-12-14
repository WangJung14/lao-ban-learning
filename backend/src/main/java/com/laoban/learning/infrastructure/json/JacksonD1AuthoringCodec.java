package com.laoban.learning.infrastructure.json;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.laoban.learning.application.port.out.D1AuthoringCodec;
import com.laoban.learning.domain.AuthoringDraft;
import com.laoban.learning.domain.D1Authoring;
import com.laoban.learning.domain.D1Authoring.Collection;
import com.laoban.learning.domain.D1Authoring.Command;
import com.laoban.learning.domain.D1Authoring.Item;
import com.laoban.learning.domain.D1Authoring.Operation;
import com.laoban.learning.domain.D1Authoring.Ref;
import com.laoban.learning.domain.LearningValidationException;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.UUID;

@Component
@Profile("test")
@ConditionalOnProperty(name = "learning.authoring.d1.enabled", havingValue = "true")
public class JacksonD1AuthoringCodec implements D1AuthoringCodec {
    private final D1AuthoringSchemas schemas = new D1AuthoringSchemas();

    @Override
    public D1Authoring.Create create(byte[] raw) {
        var n = D1CanonicalJson.parse(raw);
        schemas.require("CreateV2", n);
        var d = n.get("dependency");
        var pin =
                new AuthoringDraft.CatalogPin(
                        uuid(d.get("levelId")),
                        uuid(d.get("releaseId")),
                        d.get("contentDigest").asText());
        // V33 reason bound is intentionally narrower than D1 until audit storage is reconciled.
        var command =
                new AuthoringDraft.Create(
                        uuid(n.get("requestId")),
                        pin,
                        n.get("versionCode").asText(),
                        n.get("reason").asText());
        return new D1Authoring.Create(
                command,
                uuid(n.get("expectedActiveReleaseId")),
                uuid(n.get("baseReleaseId")),
                D1CanonicalJson.digest(n));
    }

    @Override
    public D1Authoring.Apply apply(byte[] raw) {
        var n = D1CanonicalJson.parse(raw);
        schemas.require("ApplyV2", n);
        var commands = new ArrayList<Command>();
        for (JsonNode c : n.get("commands")) {
            var collection = Collection.valueOf(c.get("collection").asText());
            var operation = Operation.valueOf(c.get("op").asText());
            Ref expected = c.has("expected") ? ref(collection, c.get("expected")) : null;
            Item value = null;
            if (c.has("value")) {
                var body = c.get("value");
                rejectUnsupportedStorageText(body);
                var reference =
                        ref(
                                collection,
                                body.get(collection == Collection.compatibility ? "card" : "ref"));
                value =
                        new Item(
                                collection,
                                reference,
                                D1CanonicalJson.canonical(body),
                                D1CanonicalJson.digest(body));
            }
            commands.add(new Command(collection, operation, expected, value));
        }
        return new D1Authoring.Apply(
                uuid(n.get("requestId")),
                n.get("expectedDraftVersion").asLong(),
                java.util.List.copyOf(commands),
                D1CanonicalJson.digest(n));
    }

    @Override
    public String page(
            D1Authoring.Page page,
            java.util.Map<UUID, java.util.List<com.laoban.learning.domain.D1Editorial.View>>
                    views) {
        var result = JsonNodeFactory.instance.objectNode();
        result.put("draftVersion", page.version());
        if (page.nextCursor() == null) result.putNull("nextCursor");
        else result.put("nextCursor", page.nextCursor());
        var items = result.putArray("items");
        for (Item item : page.items()) {
            JsonNode body =
                    D1CanonicalJson.parseStored(
                            item.canonicalBody().getBytes(StandardCharsets.UTF_8));
            if (!item.bodyDigest().equals(D1CanonicalJson.digest(body)))
                throw new LearningValidationException(
                        "INVALID_CONTENT", "Persisted body digest mismatch");
            var row = items.addObject();
            row.put("collection", item.collection().name());
            row.set("value", body);
            var subjects = row.putArray("reviewSubjects");
            var itemViews = views.get(item.ref().id());
            if (itemViews == null)
                throw new IllegalStateException("Missing server-derived review projection");
            for (var view : itemViews) {
                var entry = subjects.addObject();
                var subject = entry.putObject("item");
                subject.put("kind", view.subject().kind());
                subject.set(
                        "subject",
                        D1CanonicalJson.parse(
                                view.subject()
                                        .canonicalSubject()
                                        .getBytes(StandardCharsets.UTF_8)));
                entry.put("bodyDigest", view.subject().bodyDigest()).put("state", view.state());
                if (view.reviewId() == null) entry.putNull("currentReview");
                else
                    entry.putObject("currentReview")
                            .put("reviewId", view.reviewId().toString())
                            .put("reviewDigest", view.reviewDigest());
            }
        }
        schemas.require("ItemPage", result);
        return D1CanonicalJson.canonical(result);
    }

    private static void rejectUnsupportedStorageText(JsonNode node) {
        if (node.isTextual() && node.asText().indexOf(0) >= 0)
            throw new LearningValidationException(
                    "INVALID_CONTENT", "NUL cannot be persisted in PostgreSQL JSONB");
        if (node.isObject()) {
            var fields = node.fields();
            while (fields.hasNext()) {
                var field = fields.next();
                if (field.getKey().indexOf(0) >= 0)
                    throw new LearningValidationException("INVALID_CONTENT", "NUL key");
                rejectUnsupportedStorageText(field.getValue());
            }
        } else if (node.isArray()) for (JsonNode child : node) rejectUnsupportedStorageText(child);
    }

    private static Ref ref(Collection collection, JsonNode n) {
        return new Ref(
                uuid(n.get("id")),
                n.get(
                                collection == Collection.cards
                                                || collection == Collection.compatibility
                                        ? "semanticVersion"
                                        : "revision")
                        .asLong());
    }

    private static UUID uuid(JsonNode node) {
        return node.isNull() ? null : UUID.fromString(node.asText());
    }
}
