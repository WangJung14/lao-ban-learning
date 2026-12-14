package com.laoban.learning.infrastructure.json;

import static com.laoban.learning.domain.AuthoringDraft.require;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.laoban.learning.domain.D1AudioAttestation.Candidate;
import com.laoban.learning.domain.D1AudioAttestation.Command;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

public final class D1AudioAttestationJson {
    private D1AudioAttestationJson() {}

    public static String assetRef(UUID id, UUID reviewer, Candidate candidate, Command command) {
        JsonNode reading = parse(candidate.readingBody());
        JsonNode catalog = parse(candidate.catalogJson());
        require(
                candidate.matches(command)
                        && D1CanonicalJson.digest(reading).equals(candidate.readingDigest())
                        && reading.path("ref")
                                .path("id")
                                .asText()
                                .equals(candidate.reading().id().toString())
                        && reading.path("ref").path("revision").asLong()
                                == candidate.reading().revision()
                        && catalog.path("entityId")
                                .asText()
                                .equals(reading.path("word").path("id").asText())
                        && catalog.path("revisionNo").asLong()
                                == reading.path("word").path("revision").asLong()
                        && catalog.path("assetId").asText().equals(candidate.assetId().toString())
                        && catalog.path("sha256").asText().equals(candidate.sha256())
                        && catalog.path("sizeBytes").asLong() == candidate.sizeBytes()
                        && catalog.path("format").asText().equals(candidate.format()),
                "INVALID_CONTENT",
                "Audio association and reading identity differ");
        var expected =
                D1ReadingProfile.contextual(
                        candidate.hanzi(), reading.path("displayPinyin").asText());
        var linked =
                D1ReadingProfile.contextual(candidate.hanzi(), catalog.path("reading").asText());
        boolean match =
                expected.equals(linked) && expected.size() == reading.path("syllables").size();
        for (int i = 0; match && i < expected.size(); i++) {
            var syllable = expected.get(i);
            JsonNode row = reading.path("syllables").get(i);
            match =
                    syllable.base().equals(row.path("base").asText())
                            && syllable.tone() == row.path("tone").asInt(-1)
                            && syllable.erhua() == row.path("erhua").asBoolean();
        }
        require(match, "INVALID_CONTENT", "Catalog audio reading and D1 syllables differ");
        var ref = JsonNodeFactory.instance.objectNode();
        ref.set("catalog", catalog);
        ref.put("associationId", candidate.associationId().toString());
        ref.put("assetRowVersion", candidate.assetRowVersion());
        ref.set("reading", reading.path("ref"));
        ref.set("role", reading.path("role"));
        ref.set("context", reading.path("context"));
        var binding =
                JsonNodeFactory.instance
                        .objectNode()
                        .put("purpose", "LEARNING_AUDIO_ATTESTATION_V1")
                        .put("decisionId", id.toString())
                        .put("reviewerId", reviewer.toString())
                        .put("draftId", candidate.draftId().toString())
                        .put("draftVersion", candidate.draftVersion())
                        .put("readingDigest", candidate.readingDigest())
                        .put("requestPin", command.requestPin());
        binding.set("assetRef", ref.deepCopy());
        ref.put("attestationDigest", D1CanonicalJson.digest(binding));
        new D1AuthoringSchemas().require("AssetRef", ref);
        return D1CanonicalJson.canonical(ref);
    }

    private static JsonNode parse(String value) {
        return D1CanonicalJson.parseStored(value.getBytes(StandardCharsets.UTF_8));
    }
}
