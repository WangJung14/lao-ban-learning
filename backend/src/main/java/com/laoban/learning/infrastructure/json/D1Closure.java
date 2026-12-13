package com.laoban.learning.infrastructure.json;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.laoban.learning.domain.LearningValidationException;
import com.laoban.learning.domain.QuizRubricDomainRules;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Deterministic semantic validation of persisted D1 author bodies against catalog context. No
 * database writes, grants, or assertion of publication readiness.
 */
final class D1Closure {
    private static final List<String> KINDS =
            List.of("HANZI_TO_MEANING", "MEANING_TO_HANZI", "HANZI_TO_PINYIN", "AUDIO_TO_HANZI");
    private static final Map<String, String> ANSWERS =
            Map.of(
                    "HANZI_TO_MEANING",
                    "MEANING",
                    "MEANING_TO_HANZI",
                    "HANZI",
                    "HANZI_TO_PINYIN",
                    "PINYIN",
                    "AUDIO_TO_HANZI",
                    "HANZI");

    static final class Issues {
        private final ArrayNode rows = JsonNodeFactory.instance.arrayNode();
        private long total;

        void add(String code, String reference, String message) {
            total++;
            if (rows.size() < 100)
                rows.addObject()
                        .put("code", code)
                        .put("reference", reference)
                        .put("message", message);
        }

        void require(boolean ok, String code, String reference, String message) {
            if (!ok) add(code, reference, message);
        }

        void additional(long unreported) {
            if (unreported < 0) throw new IllegalArgumentException("Negative issue count");
            total += unreported;
        }

        void attach(ObjectNode report) {
            report.set("issues", rows);
            report.put("totalIssues", total).put("truncated", total > rows.size());
        }
    }

    private D1Closure() {}

    private static String key(JsonNode n) {
        return D1CanonicalJson.canonical(n);
    }

    private static String id(JsonNode n) {
        return n.path("id").asText();
    }

    private static String pin(JsonNode n) {
        return id(n)
                + ":"
                + n.path(n.has("semanticVersion") ? "semanticVersion" : "revision").asLong();
    }

    private static String ref(JsonNode n) {
        return pin(n.path("ref"));
    }

    private static String string(JsonNode n, String field) {
        return n.path(field).asText();
    }

    private static boolean eq(JsonNode a, JsonNode b) {
        return a != null
                && b != null
                && !a.isMissingNode()
                && !b.isMissingNode()
                && key(a).equals(key(b));
    }

    private static Map<String, JsonNode> index(JsonNode rows, Issues issues, String collection) {
        Map<String, JsonNode> result = new HashMap<>();
        Set<String> ids = new HashSet<>();
        for (JsonNode row : rows) {
            String p = ref(row);
            if (!ids.add(id(row.path("ref"))) || result.put(p, row) != null)
                issues.add("DUPLICATE_ID", collection + ":" + p, "Duplicate stable identity");
        }
        return result;
    }

    static void validate(JsonNode c, JsonNode ctx, Issues issues) {
        issues.require(
                eq(c.path("dependency"), ctx.path("dependency")),
                "DEPENDENCY",
                "catalog",
                "Catalog dependency differs");
        Map<String, JsonNode> words = new HashMap<>();
        Map<String, Map<Integer, JsonNode>> occurrences = new HashMap<>();
        Map<String, String> glyphByCharacter = new HashMap<>();
        Map<String, String> characterByGlyph = new HashMap<>();
        Set<String> distinctHanzi = new HashSet<>();
        Set<String> wordIds = new HashSet<>();
        for (JsonNode w : ctx.path("words")) {
            String p = pin(w);
            if (words.put(p, w) != null
                    || !wordIds.add(id(w))
                    || !distinctHanzi.add(string(w, "hanzi")))
                issues.add("CONTEXT_DUPLICATE_WORD", p, "Duplicate catalog word identity or Hanzi");
        }
        for (JsonNode o : ctx.path("occurrences")) {
            String w = pin(o.path("word"));
            String ch = pin(o.path("character"));
            int position = o.path("position").asInt(-1);
            String hanzi = string(o, "hanzi");
            JsonNode word = words.get(w);
            int[] glyphs = word == null ? new int[0] : string(word, "hanzi").codePoints().toArray();
            boolean good =
                    position >= 0
                            && position < glyphs.length
                            && hanzi.equals(new String(Character.toChars(glyphs[position])))
                            && Character.UnicodeScript.of(glyphs[position])
                                    == Character.UnicodeScript.HAN;
            if (!good)
                issues.add(
                        "CONTEXT_OCCURRENCE",
                        w + ":" + position,
                        "Occurrence does not match exact Hanzi position");
            if (occurrences.computeIfAbsent(w, k -> new HashMap<>()).put(position, o) != null)
                issues.add(
                        "CONTEXT_OCCURRENCE", w + ":" + position, "Duplicate catalog occurrence");
            String priorGlyph = glyphByCharacter.putIfAbsent(ch, hanzi);
            String priorChar = characterByGlyph.putIfAbsent(hanzi, ch);
            if (priorGlyph != null && !priorGlyph.equals(hanzi)
                    || priorChar != null && !priorChar.equals(ch))
                issues.add("CHARACTER_PIN", ch, "Character identity and glyph conflict");
        }
        for (String wordKey : words.keySet().stream().sorted().toList()) {
            var entry = Map.entry(wordKey, words.get(wordKey));
            int length =
                    string(entry.getValue(), "hanzi")
                            .codePointCount(0, string(entry.getValue(), "hanzi").length());
            if (occurrences.getOrDefault(entry.getKey(), Map.of()).size() != length)
                issues.add(
                        "CONTEXT_CLOSURE",
                        entry.getKey(),
                        "Catalog occurrence coverage incomplete");
        }

        var targets = index(c.path("targets"), issues, "targets");
        var readings = index(c.path("readings"), issues, "readings");
        var rubrics = index(c.path("rubrics"), issues, "rubrics");
        var templates = index(c.path("templates"), issues, "templates");
        var cards = index(c.path("cards"), issues, "cards");
        var policies = index(c.path("policies"), issues, "policies");
        if (words.isEmpty()) issues.add("CATALOG_EMPTY", "catalog", "Catalog contains no words");
        Set<String> targetWords = new HashSet<>();
        for (JsonNode t : c.path("targets")) {
            String w = pin(t.path("word"));
            if (!words.containsKey(w) || !targetWords.add(w))
                issues.add(
                        "TARGET_CLOSURE",
                        ref(t),
                        "Target must cover one exact unique catalog word");
            safe(t.path("primaryGlossVi").asText(), ref(t), issues);
            safe(t.path("usageBoundary").asText(), ref(t), issues);
        }
        for (String w : words.keySet().stream().sorted().toList())
            if (!targetWords.contains(w))
                issues.add("TARGET_MISSING", w, "No primary target for catalog word");

        Map<String, Integer> lexical = new HashMap<>();
        for (JsonNode r : c.path("readings")) {
            String p = ref(r);
            String target = pin(r.path("target"));
            JsonNode t = targets.get(target);
            String w = pin(r.path("word"));
            JsonNode word = words.get(w);
            if (t == null || !eq(t.path("word"), r.path("word")) || word == null)
                issues.add("READING_CLOSURE", p, "Reading target or catalog word pin is missing");
            if ("LEXICAL".equals(string(r, "role"))) lexical.merge(target, 1, Integer::sum);
            if ("CONTEXTUAL_SURFACE".equals(string(r, "role")) && r.path("context").isNull())
                issues.add("READING_CONTEXT", p, "Contextual reading requires context");
            if (word != null) reading(r, word, occurrences.getOrDefault(w, Map.of()), issues);
        }
        for (String t : targets.keySet().stream().sorted().toList())
            if (lexical.getOrDefault(t, 0) != 1)
                issues.add(
                        "LEXICAL_READING_REQUIRED", t, "Exactly one lexical reading is required");

        for (JsonNode r : c.path("rubrics")) {
            String p = ref(r);
            JsonNode reading = readings.get(pin(r.path("reading")));
            JsonNode target = targets.get(pin(r.path("target")));
            if (target == null
                    || reading == null
                    || !eq(reading.path("target"), r.path("target"))) {
                issues.add("RUBRIC_CLOSURE", p, "Rubric must bind exact target and reading");
                continue;
            }
            if (!eq(r.path("normalizationVersion"), reading.path("normalizationVersion")))
                issues.add("NORMALIZATION_VERSION", p, "Rubric and reading normalization differ");
            Set<String> accepted = new HashSet<>();
            String answerKind = ANSWERS.get(string(r, "kind"));
            for (JsonNode answer : r.path("accepted")) {
                if (!answerKind.equals(string(answer, "kind")) || !accepted.add(key(answer)))
                    issues.add(
                            "ANSWER_KIND_OR_DUPLICATE",
                            p,
                            "Accepted answer has wrong kind or duplicate");
                if ("PINYIN".equals(string(answer, "kind")))
                    syllables(answer.path("syllables"), p, issues);
                else safe(string(answer, "value"), p, issues);
            }
            JsonNode word = words.get(pin(target.path("word")));
            if (word != null) {
                boolean matches = false;
                for (JsonNode answer : r.path("accepted")) {
                    matches |=
                            switch (string(r, "kind")) {
                                case "HANZI_TO_MEANING" ->
                                        string(answer, "value")
                                                .equals(string(target, "primaryGlossVi"));
                                case "MEANING_TO_HANZI", "AUDIO_TO_HANZI" ->
                                        string(answer, "value").equals(string(word, "hanzi"));
                                case "HANZI_TO_PINYIN" ->
                                        eq(answer.path("syllables"), reading.path("syllables"));
                                default -> false;
                            };
                }
                if (!matches)
                    issues.add(
                            "ANSWER_TARGET_MISMATCH",
                            p,
                            "Accepted answers omit authoritative target answer");
            }
        }

        Set<String> bundleIds = new HashSet<>();
        Set<String> coverage = new HashSet<>();
        Set<String> audioTuples = new HashSet<>();
        Set<String> attestations = new HashSet<>();
        for (JsonNode a : ctx.path("assets"))
            if (!audioTuples.add(key(a)))
                issues.add("MEDIA_TUPLE", "catalog", "Duplicate audio tuple");
        for (JsonNode a : ctx.path("attestations"))
            if (!attestations.add(key(a)))
                issues.add("ATTESTATION_PIN", "catalog", "Duplicate audio attestation");
        for (JsonNode t : c.path("templates")) {
            String p = ref(t);
            JsonNode rubric = rubrics.get(pin(t.path("rubric")));
            JsonNode reading = readings.get(pin(t.path("reading")));
            String kind = string(t, "kind");
            if (rubric == null
                    || reading == null
                    || !eq(rubric.path("target"), t.path("target"))
                    || !eq(rubric.path("reading"), t.path("reading"))
                    || !kind.equals(string(rubric, "kind"))) {
                issues.add(
                        "TEMPLATE_CLOSURE", p, "Template must bind exact rubric, reading and kind");
                continue;
            }
            coverage.add(pin(t.path("target")) + ":" + kind);
            JsonNode cue = t.path("cue");
            boolean audio = "AUDIO".equals(string(cue, "kind"));
            if (audio != "AUDIO_TO_HANZI".equals(kind))
                issues.add("CUE_KIND", p, "Audio cue required only for audio question");
            if (audio) {
                JsonNode a = cue.path("asset");
                JsonNode catalog = a.path("catalog");
                if (!string(catalog, "entityId").equals(id(reading.path("word")))
                        || catalog.path("revisionNo").asLong()
                                != reading.path("word").path("revision").asLong()
                        || !eq(a.path("reading"), reading.path("ref"))
                        || !eq(a.path("role"), reading.path("role"))
                        || !eq(a.path("context"), reading.path("context"))
                        || !eq(cue.path("context"), reading.path("context"))
                        || !audioTuples.contains(key(catalog)))
                    issues.add(
                            "MEDIA_TUPLE", p, "Audio does not match exact sealed catalog reading");
                if (!attestations.contains(key(a)))
                    issues.add(
                            "ATTESTATION_PIN", p, "No independently produced reading attestation");
            } else {
                String cueText = string(cue, "text");
                safe(cueText, p, issues);
                JsonNode word = words.get(pin(reading.path("word")));
                if (word != null) {
                    boolean hasHanzi = cueText.contains(string(word, "hanzi"));
                    if (kind.equals("MEANING_TO_HANZI") ? hasHanzi : !hasHanzi)
                        issues.add(
                                "CUE_TARGET_MISMATCH", p, "Cue leaks answer or omits pinned Hanzi");
                }
            }
            Set<String> accepted = new HashSet<>();
            for (JsonNode a : rubric.path("accepted")) accepted.add(key(a));
            for (JsonNode b : t.path("bundles")) {
                String bp = pin(b.path("ref"));
                if (!bundleIds.add(id(b.path("ref"))))
                    issues.add("DUPLICATE_BUNDLE", bp, "Bundle identity reused");
                Set<String> optionIds = new HashSet<>(),
                        displays = new HashSet<>(),
                        answers = new HashSet<>();
                int correct = 0;
                for (JsonNode o : b.path("options")) {
                    JsonNode a = o.path("answer");
                    boolean isCorrect = "CORRECT".equals(string(o, "judgment"));
                    if (isCorrect) correct++;
                    if (!optionIds.add(string(o, "id"))
                            || !displays.add(string(o, "display"))
                            || !answers.add(key(a)))
                        issues.add(
                                "OPTION_COLLISION",
                                bp,
                                "Duplicate option identity, display or canonical answer");
                    if (!ANSWERS.get(kind).equals(string(a, "kind"))
                            || accepted.contains(key(a)) != isCorrect)
                        issues.add(
                                "RUBRIC_OPTION_MISMATCH",
                                bp,
                                "Option judgment contradicts accepted answers");
                    if (!o.path("target").isNull() && !targets.containsKey(pin(o.path("target"))))
                        issues.add("OPTION_TARGET", bp, "Option target pin missing");
                    safe(string(o, "display"), bp, issues);
                    if ("PINYIN".equals(string(a, "kind")))
                        syllables(a.path("syllables"), bp, issues);
                }
                if (correct != 1)
                    issues.add("OPTION_CORRECT_COUNT", bp, "Exactly one correct option required");
            }
        }

        Map<String, Integer> cardCount = new HashMap<>();
        for (JsonNode card : c.path("cards")) {
            String p = ref(card);
            String target = pin(card.path("target"));
            cardCount.merge(target, 1, Integer::sum);
            JsonNode rubric = rubrics.get(pin(card.path("rubric")));
            if (!targets.containsKey(target)
                    || rubric == null
                    || !eq(rubric.path("target"), card.path("target"))
                    || !eq(rubric.path("kind"), card.path("direction"))
                    || !policies.containsKey(pin(card.path("policy"))))
                issues.add(
                        "CARD_CLOSURE",
                        p,
                        "Card target, recognition rubric or policy pin is invalid");
        }
        for (String target : targets.keySet().stream().sorted().toList()) {
            if (cardCount.getOrDefault(target, 0) != 1)
                issues.add("CARD_COVERAGE", target, "Exactly one primary card required");
            for (String kind : KINDS)
                if (!coverage.contains(target + ":" + kind))
                    issues.add("QUIZ_COVERAGE", target + ":" + kind, "Required quiz kind missing");
        }
        for (JsonNode p : c.path("policies")) {
            JsonNode config = p.path("config");
            if (!string(p, "configDigest").equals(D1CanonicalJson.digest(config))
                    || !string(p, "weightsDigest")
                            .equals(D1CanonicalJson.digest(config.path("weights"))))
                issues.add(
                        "POLICY_DIGEST",
                        ref(p),
                        "Policy or weights digest differs from actual config");
            try {
                if (new java.math.BigDecimal(string(config, "requestRetention"))
                                        .compareTo(new java.math.BigDecimal("0.90"))
                                != 0
                        || new java.math.BigDecimal(config.path("weights").get(20).asText())
                                        .signum()
                                <= 0)
                    issues.add(
                            "POLICY_CONFIG",
                            ref(p),
                            "Retention or decay weight violates existing policy");
            } catch (RuntimeException e) {
                issues.add("POLICY_CONFIG", ref(p), "Invalid numeric policy configuration");
            }
        }
        for (JsonNode x : c.path("compatibility")) {
            JsonNode card = cards.get(pin(x.path("card")));
            if (card == null
                    || !eq(card.path("anchorDigest"), x.path("anchorDigest"))
                    || !eq(card.path("target"), x.path("target"))
                    || !eq(card.path("rubric"), x.path("rubric")))
                issues.add(
                        "COMPATIBILITY_PIN",
                        pin(x.path("card")),
                        "Compatibility does not bind exact card anchor");
            if ("UNRESOLVED".equals(string(x, "outcome")))
                issues.add(
                        "COMPATIBILITY_UNRESOLVED",
                        pin(x.path("card")),
                        "Compatibility decision is unresolved");
        }
    }

    private static void reading(
            JsonNode r, JsonNode word, Map<Integer, JsonNode> catalog, Issues issues) {
        String p = ref(r);
        int[] chars = string(word, "hanzi").codePoints().toArray();
        JsonNode syllables = r.path("syllables");
        String raw = string(r, "displayPinyin");
        try {
            var normalized = D1ReadingProfile.contextual(string(word, "hanzi"), raw);
            boolean good = normalized.size() == syllables.size();
            for (int i = 0; good && i < normalized.size(); i++) {
                var expected = normalized.get(i);
                JsonNode author = syllables.get(i);
                good =
                        expected.base().equals(string(author, "base"))
                                && expected.tone() == author.path("tone").asInt()
                                && expected.erhua() == author.path("erhua").asBoolean();
                JsonNode align = r.path("alignment").path(i);
                JsonNode positions = align.path("positions");
                good &=
                        align.path("syllableIndex").asInt(-1) == i
                                && positions.size() == (expected.erhua() ? 2 : 1)
                                && positions.path(0).asInt(-1) == i
                                && (!expected.erhua() || positions.path(1).asInt(-1) == i + 1);
            }
            good &= r.path("alignment").size() == normalized.size();
            if (!good)
                issues.add(
                        "READING_ALIGNMENT",
                        p,
                        "Display Pinyin, syllables or codepoint alignment differs");
        } catch (LearningValidationException e) {
            issues.add("READING_PROFILE", p, "Display reading violates the pinned D1 profile");
        }
        Set<Integer> seen = new HashSet<>();
        for (JsonNode o : r.path("occurrences")) {
            int pos = o.path("position").asInt(-1);
            if (!seen.add(pos) || !catalog.containsKey(pos) || !eq(catalog.get(pos), o))
                issues.add(
                        "OCCURRENCE_PIN",
                        p,
                        "Reading occurrence differs from exact catalog occurrence");
        }
        if (seen.size() != chars.length)
            issues.add("OCCURRENCE_CLOSURE", p, "Reading does not cover all Hanzi codepoints");
    }

    private static void syllables(JsonNode values, String reference, Issues issues) {
        for (int i = 0; i < values.size(); i++) {
            JsonNode syllable = values.get(i);
            if (!D1ReadingProfile.legal(string(syllable, "base"))
                    || syllable.path("erhua").asBoolean()
                            && (i != values.size() - 1 || "er".equals(string(syllable, "base"))))
                issues.add("ANSWER_PROFILE", reference, "Invalid syllable or non-terminal erhua");
        }
    }

    private static void safe(String text, String reference, Issues issues) {
        try {
            QuizRubricDomainRules.validateSafeText(text, "author text", 1000);
        } catch (LearningValidationException e) {
            issues.add("UNSAFE_AUTHOR_TEXT", reference, "Text violates existing safe text rules");
        }
    }
}
