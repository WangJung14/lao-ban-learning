package com.laoban.learning.infrastructure.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.laoban.learning.domain.LearningValidationException;

import org.junit.jupiter.api.Test;

import java.util.UUID;

class D1MaterializationProjectionTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void mapsExactPolicyAndCardWithoutReusingD1DigestAsLegacyDigest() throws Exception {
        try (var in = getClass().getResourceAsStream("/learning/d1-closure-fixture.json")) {
            var source = json.readTree(in).path("input");
            var policy = (ObjectNode) source.path("policies").get(0);
            policy.put("configDigest", D1CanonicalJson.digest(policy.path("config")));
            policy.put(
                    "weightsDigest", D1CanonicalJson.digest(policy.path("config").path("weights")));
            var row = D1MaterializationProjection.policy(policy);
            assertThat(row.ref().id())
                    .isEqualTo(UUID.fromString(policy.path("ref").path("id").asText()));
            assertThat(row.sourcePolicyVersion()).isEqualTo("test-only");
            assertThat(row.canonicalDocument()).contains("UTC_CALENDAR_DAY");
            var card = (ObjectNode) source.path("cards").get(0);
            var mapped = D1MaterializationProjection.card(card);
            assertThat(mapped.direction()).isEqualTo("RECOGNIZE_MEANING");
            assertThat(mapped.policy()).isEqualTo(row.ref());
            assertThat(mapped.semanticDigest()).isNotEqualTo(mapped.sourceAnchor());
            ((ObjectNode) card.path("ref")).put("semanticVersion", 2147483648L);
            assertThatThrownBy(() -> D1MaterializationProjection.card(card))
                    .isInstanceOf(LearningValidationException.class);
        }
    }

    @Test
    void mapsMarkedReadingOnlyWhenLegacyAndD1Agree() throws Exception {
        var reading =
                json.readTree(
                        """
{"displayPinyin":"nǐ","syllables":[{"base":"ni","tone":3,"erhua":false}]}
""");
        assertThat(D1MaterializationProjection.legacyReading(reading, "你")).isEqualTo("ni:3");
        var erhua =
                json.readTree(
                        """
{"displayPinyin":"huār","syllables":[{"base":"hua","tone":1,"erhua":true}]}
""");
        assertThatThrownBy(() -> D1MaterializationProjection.legacyReading(erhua, "花儿"))
                .isInstanceOf(LearningValidationException.class);
    }
}
