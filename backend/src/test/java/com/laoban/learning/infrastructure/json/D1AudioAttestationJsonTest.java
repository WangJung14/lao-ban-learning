package com.laoban.learning.infrastructure.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.laoban.learning.domain.D1AudioAttestation.Candidate;
import com.laoban.learning.domain.D1AudioAttestation.Command;
import com.laoban.learning.domain.D1AudioAttestation.Decision;
import com.laoban.learning.domain.D1Authoring.Ref;
import com.laoban.learning.domain.LearningValidationException;

import org.junit.jupiter.api.Test;

import java.util.UUID;

class D1AudioAttestationJsonTest {
    private final ObjectMapper json = new ObjectMapper();

    private Candidate candidate(JsonNode reading, JsonNode catalog) {
        return new Candidate(
                UUID.randomUUID(),
                2,
                new Ref(UUID.fromString(reading.path("ref").path("id").asText()), 1),
                D1CanonicalJson.digest(reading),
                D1CanonicalJson.canonical(reading),
                UUID.randomUUID(),
                UUID.fromString(catalog.path("assetId").asText()),
                7,
                "谢谢",
                "MP3",
                catalog.path("sha256").asText(),
                catalog.path("sizeBytes").asLong(),
                D1CanonicalJson.canonical(catalog));
    }

    private Command command(Candidate candidate) {
        return new Command(
                UUID.randomUUID(),
                candidate.draftVersion(),
                candidate.reading(),
                candidate.readingDigest(),
                candidate.associationId(),
                candidate.assetRowVersion(),
                candidate.sha256(),
                null,
                Decision.APPROVED,
                "synthetic-review-evidence");
    }

    @Test
    void evidenceUsesExactReadingAssociationAndReviewerAndRejectsWrongTone() throws Exception {
        try (var in = getClass().getResourceAsStream("/learning/d1-closure-fixture.json")) {
            var fixture = json.readTree(in);
            var reading = fixture.path("input").path("readings").get(0);
            var catalog = (ObjectNode) fixture.path("context").path("assets").get(0);
            var candidate = candidate(reading, catalog);
            var command = command(candidate);
            UUID id = UUID.randomUUID(), reviewer = UUID.randomUUID();
            var first = D1AudioAttestationJson.assetRef(id, reviewer, candidate, command);
            var ref = json.readTree(first);
            assertThat(ref.path("associationId").asText())
                    .isEqualTo(candidate.associationId().toString());
            assertThat(ref.path("assetRowVersion").asLong()).isEqualTo(7);
            assertThat(first)
                    .isEqualTo(D1AudioAttestationJson.assetRef(id, reviewer, candidate, command));
            assertThat(first)
                    .isNotEqualTo(
                            D1AudioAttestationJson.assetRef(
                                    id, UUID.randomUUID(), candidate, command));
            catalog.put("reading", "xiéxie");
            var wrong = candidate(reading, catalog);
            assertThatThrownBy(
                            () ->
                                    D1AudioAttestationJson.assetRef(
                                            id, reviewer, wrong, command(wrong)))
                    .isInstanceOf(LearningValidationException.class);
        }
    }
}
