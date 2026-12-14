package com.laoban.learning.infrastructure.json;

import static com.laoban.learning.domain.AuthoringDraft.require;

import com.fasterxml.jackson.databind.JsonNode;
import com.laoban.learning.domain.CardPolicyDomainRules;
import com.laoban.learning.domain.LearningValidationException;
import com.laoban.learning.domain.PinyinNormalizer;
import com.laoban.learning.domain.QuizRubricDomainRules;
import com.laoban.learning.domain.TargetDomainRules;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Exact V31 row projections. Never persist a lossy or partially reviewed D1 graph. */
final class D1MaterializationProjection {
    private D1MaterializationProjection() {}

    record Ref(UUID id, int revision) {}

    record TargetRow(
            Ref ref,
            Ref word,
            Ref reading,
            String targetCode,
            String gloss,
            String canonicalReading,
            String contextNote,
            String provenance,
            String semanticDigest) {}

    record PolicyRow(
            Ref ref,
            String sourcePolicyVersion,
            String schemaVersion,
            String canonicalDocument,
            String semanticDigest) {}

    record CardRow(
            Ref ref,
            Ref target,
            Ref rubric,
            Ref policy,
            String direction,
            String sourceAnchor,
            String semanticDigest) {}

    static TargetRow target(JsonNode target, JsonNode reading, JsonNode word) {
        Ref ref = ref(target.path("ref"));
        Ref wordRef = ref(target.path("word"));
        Ref readingRef = ref(reading.path("ref"));
        require(
                ref.equals(ref(reading.path("target")))
                        && wordRef.equals(ref(reading.path("word")))
                        && wordRef.equals(ref(word))
                        && "LEXICAL".equals(reading.path("role").asText()),
                "MATERIALIZATION_TARGET_PIN",
                "Exact primary lexical reading and word required");
        String code = TargetDomainRules.validateTargetCode(target.path("targetCode").asText());
        String gloss =
                TargetDomainRules.validateSenseGlossVi(target.path("primaryGlossVi").asText());
        require(
                code.equals(target.path("targetCode").asText())
                        && gloss.equals(target.path("primaryGlossVi").asText()),
                "MATERIALIZATION_TARGET_LOSS",
                "V31 would change reviewed target text");
        String canonical = legacyReading(reading, word.path("hanzi").asText());
        String note = target.path("usageBoundary").asText();
        QuizRubricDomainRules.validateSafeText(note, "usageBoundary", 1000);
        require(
                note.length() <= 1000 && note.equals(note.trim()),
                "MATERIALIZATION_TARGET_LOSS",
                "V31 would change reviewed usage boundary");
        // The provenance of this projection is the exact server editorial receipt, not a new
        // assertion about the linguistic source.
        String evidence =
                TargetDomainRules.validateProvenanceRef(
                        "d1-review:"
                                + UUID.fromString(target.path("review").path("reviewId").asText()));
        String digest =
                TargetDomainRules.computeTargetRevisionDigest(
                        ref.id(),
                        wordRef.id(),
                        wordRef.revision(),
                        gloss,
                        canonical,
                        note,
                        evidence);
        return new TargetRow(
                ref, wordRef, readingRef, code, gloss, canonical, note, evidence, digest);
    }

    static String legacyReading(JsonNode reading, String hanzi) {
        String display = reading.path("displayPinyin").asText();
        var d1 = D1ReadingProfile.contextual(hanzi, display);
        require(
                d1.size() == reading.path("syllables").size()
                        && d1.stream().noneMatch(D1ReadingProfile.Syllable::erhua),
                "MATERIALIZATION_READING_EXTENSION",
                "V31 requires an explicit extension for attached erhua");
        var v1 = PinyinNormalizer.normalize(display, PinyinNormalizer.NotationMode.MARKED);
        require(
                v1.size() == d1.size(),
                "MATERIALIZATION_READING_EXTENSION",
                "Legacy and D1 reading segmentation differs");
        for (int i = 0; i < v1.size(); i++) {
            var actual = reading.path("syllables").get(i);
            require(
                    v1.get(i).base().equals(d1.get(i).base())
                            && v1.get(i).tone() == d1.get(i).tone()
                            && d1.get(i).base().equals(actual.path("base").asText())
                            && d1.get(i).tone() == actual.path("tone").asInt(-1)
                            && !actual.path("erhua").asBoolean(),
                    "MATERIALIZATION_READING_EXTENSION",
                    "Legacy and D1 reading semantics differ");
        }
        return PinyinNormalizer.canonicalMarkedKey(display);
    }

    static PolicyRow policy(JsonNode source) {
        Ref ref = ref(source.path("ref"));
        var doc = D1PolicyMapping.toDomain(source);
        String schema = "D1_FSRS6_MAPPING_V1";
        String json = CardPolicyDomainRules.toCanonicalPolicyJson(doc);
        String digest =
                CardPolicyDomainRules.computePolicyDigest(
                        ref.id(),
                        ref.revision(),
                        CardPolicyDomainRules.APPROVED_ALGORITHM,
                        CardPolicyDomainRules.APPROVED_LIBRARY_PIN,
                        CardPolicyDomainRules.APPROVED_TARGET_RETENTION,
                        schema,
                        json);
        return new PolicyRow(ref, source.path("policyVersion").asText(), schema, json, digest);
    }

    static CardRow card(JsonNode source) {
        Ref ref = ref(source.path("ref"));
        Ref target = ref(source.path("target"));
        Ref rubric = ref(source.path("rubric"));
        Ref policy = ref(source.path("policy"));
        require(
                "HANZI_TO_MEANING".equals(source.path("direction").asText()),
                "MATERIALIZATION_CARD_DIRECTION",
                "Only the primary recognition card maps to V31");
        String direction = CardPolicyDomainRules.PRIMARY_DIRECTION_CODE;
        CardPolicyDomainRules.validateDirection(direction);
        return new CardRow(
                ref,
                target,
                rubric,
                policy,
                direction,
                source.path("anchorDigest").asText(),
                CardPolicyDomainRules.computeCardVersionDigest(
                        ref.id(),
                        ref.revision(),
                        target.id(),
                        target.revision(),
                        rubric.id(),
                        rubric.revision(),
                        policy.id(),
                        policy.revision()));
    }

    private static Ref ref(JsonNode node) {
        long revision =
                node.path(node.has("semanticVersion") ? "semanticVersion" : "revision").asLong();
        require(
                revision > 0 && revision <= Integer.MAX_VALUE,
                "MATERIALIZATION_REVISION_RANGE",
                "D1 revision exceeds V31 integer range");
        return new Ref(UUID.fromString(node.path("id").asText()), (int) revision);
    }

    private static String key(JsonNode ref) {
        return ref.path("id").asText() + ":" + ref.path("revision").asLong();
    }

    static void diagnose(JsonNode definitions, JsonNode context, D1Closure.Issues issues) {
        Map<String, JsonNode> words = new HashMap<>();
        Map<String, JsonNode> lexical = new HashMap<>();
        Map<String, Integer> templateCounts = new HashMap<>();
        for (JsonNode word : context.path("words")) words.put(key(word), word);
        for (JsonNode reading : definitions.path("readings")) {
            if ("LEXICAL".equals(reading.path("role").asText()))
                lexical.put(key(reading.path("target")), reading);
            else
                issues.add(
                        "MATERIALIZATION_READING_IDENTITY",
                        key(reading.path("ref")),
                        "V31 does not preserve separate D1 reading identities and context");
        }
        for (JsonNode target : definitions.path("targets")) {
            JsonNode reading = lexical.get(key(target.path("ref")));
            JsonNode word = words.get(key(target.path("word")));
            if (reading == null || word == null || !target.has("review")) continue;
            try {
                target(target, reading, word);
            } catch (LearningValidationException e) {
                issues.add(e.code(), key(target.path("ref")), "Target cannot map exactly to V31");
            }
        }
        for (JsonNode policy : definitions.path("policies")) {
            try {
                policy(policy);
            } catch (LearningValidationException e) {
                issues.add(e.code(), key(policy.path("ref")), "Policy cannot map exactly to V31");
            }
        }
        for (JsonNode card : definitions.path("cards")) {
            try {
                card(card);
            } catch (LearningValidationException e) {
                issues.add(
                        e.code(),
                        card.path("ref").path("id").asText(),
                        "Card cannot map exactly to V31");
            }
        }
        for (JsonNode template : definitions.path("templates")) {
            String rubric = key(template.path("rubric"));
            templateCounts.merge(rubric, 1, Integer::sum);
            if (template.path("bundles").size() != 1)
                issues.add(
                        "MATERIALIZATION_MULTI_BUNDLE",
                        key(template.path("ref")),
                        "V31 stores one option bundle per rubric revision");
            if (template.path("generatorVersion").asText().length() > 32)
                issues.add(
                        "MATERIALIZATION_GENERATOR_VERSION",
                        key(template.path("ref")),
                        "V31 generator version is limited to 32 characters");
        }
        for (String rubric : templateCounts.keySet().stream().sorted().toList())
            if (templateCounts.get(rubric) > 1)
                issues.add(
                        "MATERIALIZATION_SHARED_RUBRIC",
                        rubric,
                        "Multiple D1 templates require independent reviewed bundle identity");
        for (JsonNode decision : definitions.path("compatibility"))
            issues.add(
                    "MATERIALIZATION_COMPATIBILITY_HISTORY",
                    decision.path("card").path("id").asText(),
                    "Compatibility requires authoritative prior card and semantic history");
    }
}
