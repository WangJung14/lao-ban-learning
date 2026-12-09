package com.laoban.learning.domain;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 09G.01 Pinyin & reading normalization contract (strictly separate from SearchNormalizer).
 * Preserves tone marks (0..4) and ü (lǜ != lù, nǚ != nǔ), rejects control/bidi/zero-width
 * characters, mixed tone notation, and ambiguous forms, and separates attached Erhua with #ERHUA.
 */
public final class PinyinNormalizer {
    public static final String VERSION = "09G.01-v1";
    private static final int MAX_CODEPOINTS = 128;
    private static final int MAX_UTF8_BYTES = 512;
    private static final int MAX_SYLLABLES = 32;

    private static final Map<Character, VowelTone> TONE_MAP =
            Map.ofEntries(
                    Map.entry('ā', new VowelTone('a', 1)),
                    Map.entry('á', new VowelTone('a', 2)),
                    Map.entry('ǎ', new VowelTone('a', 3)),
                    Map.entry('à', new VowelTone('a', 4)),
                    Map.entry('ē', new VowelTone('e', 1)),
                    Map.entry('é', new VowelTone('e', 2)),
                    Map.entry('ě', new VowelTone('e', 3)),
                    Map.entry('è', new VowelTone('e', 4)),
                    Map.entry('ī', new VowelTone('i', 1)),
                    Map.entry('í', new VowelTone('i', 2)),
                    Map.entry('ǐ', new VowelTone('i', 3)),
                    Map.entry('ì', new VowelTone('i', 4)),
                    Map.entry('ō', new VowelTone('o', 1)),
                    Map.entry('ó', new VowelTone('o', 2)),
                    Map.entry('ǒ', new VowelTone('o', 3)),
                    Map.entry('ò', new VowelTone('o', 4)),
                    Map.entry('ū', new VowelTone('u', 1)),
                    Map.entry('ú', new VowelTone('u', 2)),
                    Map.entry('ǔ', new VowelTone('u', 3)),
                    Map.entry('ù', new VowelTone('u', 4)),
                    Map.entry('ǖ', new VowelTone('ü', 1)),
                    Map.entry('ǘ', new VowelTone('ü', 2)),
                    Map.entry('ǚ', new VowelTone('ü', 3)),
                    Map.entry('ǜ', new VowelTone('ü', 4)));

    private record VowelTone(char base, int tone) {}

    public record Syllable(String base, int tone, boolean erhuaAttached) {
        public String canonicalToken() {
            return erhuaAttached ? base + "#ERHUA:" + tone : base + ":" + tone;
        }
    }

    private PinyinNormalizer() {}

    public static String canonicalKey(String raw) {
        List<Syllable> syllables = normalize(raw);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < syllables.size(); i++) {
            if (i > 0) {
                out.append(' ');
            }
            out.append(syllables.get(i).canonicalToken());
        }
        return out.toString();
    }

    public static List<Syllable> normalize(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new LearningValidationException(
                    "PINYIN_EMPTY", "Pinyin reading must not be blank");
        }
        validateSafetyAndBounds(raw);
        String nfc = Normalizer.normalize(raw.trim(), Normalizer.Form.NFC);
        String lowered = nfc.toLowerCase(Locale.ROOT);
        String[] tokens = lowered.split("[\\s']+");
        if (tokens.length == 0 || tokens.length > MAX_SYLLABLES) {
            throw new LearningValidationException(
                    "PINYIN_SYLLABLE_BOUNDS", "Pinyin syllable count out of bounds");
        }
        boolean sawMarked = false;
        boolean sawNumbered = false;
        List<Syllable> result = new ArrayList<>(tokens.length);
        for (String token : tokens) {
            if (token.isEmpty()) {
                continue;
            }
            boolean hasMarked = containsToneMark(token);
            boolean hasDigit = containsDigit(token);
            if (hasMarked && hasDigit) {
                throw new LearningValidationException(
                        "PINYIN_MIXED_NOTATION",
                        "Mixed marked and numbered tone notation in syllable: " + token);
            }
            if (hasMarked) {
                sawMarked = true;
            }
            if (hasDigit) {
                sawNumbered = true;
            }
            if (sawMarked && sawNumbered) {
                throw new LearningValidationException(
                        "PINYIN_MIXED_NOTATION",
                        "Mixed marked and numbered tone notation across reading");
            }
            result.add(parseSyllable(token, hasDigit));
        }
        if (result.isEmpty()) {
            throw new LearningValidationException(
                    "PINYIN_EMPTY", "Pinyin reading has no valid syllables");
        }
        return List.copyOf(result);
    }

    private static void validateSafetyAndBounds(String raw) {
        if (raw.codePointCount(0, raw.length()) > MAX_CODEPOINTS) {
            throw new LearningValidationException(
                    "PINYIN_LENGTH_EXCEEDED", "Pinyin exceeds 128 codepoints");
        }
        if (raw.getBytes(StandardCharsets.UTF_8).length > MAX_UTF8_BYTES) {
            throw new LearningValidationException(
                    "PINYIN_BYTES_EXCEEDED", "Pinyin exceeds 512 UTF-8 bytes");
        }
        for (int i = 0; i < raw.length(); ) {
            int cp = raw.codePointAt(i);
            if (Character.isISOControl(cp)
                    || Character.getType(cp) == Character.FORMAT
                    || (cp >= 0xD800 && cp <= 0xDFFF)) {
                throw new LearningValidationException(
                        "PINYIN_UNSAFE_CHARACTER", "Unsafe control, bidi, or surrogate character");
            }
            i += Character.charCount(cp);
        }
    }

    private static boolean containsToneMark(String token) {
        for (int i = 0; i < token.length(); i++) {
            if (TONE_MAP.containsKey(token.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsDigit(String token) {
        for (int i = 0; i < token.length(); i++) {
            char ch = token.charAt(i);
            if (ch >= '0' && ch <= '9') {
                return true;
            }
        }
        return false;
    }

    private static Syllable parseSyllable(String token, boolean numbered) {
        int tone = 0;
        String body = token;
        if (numbered) {
            char last = token.charAt(token.length() - 1);
            if (last < '0' || last > '5') {
                throw new LearningValidationException(
                        "PINYIN_INVALID_TONE", "Invalid numbered tone in syllable: " + token);
            }
            tone = (last == '5') ? 0 : (last - '0');
            body = token.substring(0, token.length() - 1);
            if (containsDigit(body)) {
                throw new LearningValidationException(
                        "PINYIN_INVALID_TONE", "Multiple digits in syllable: " + token);
            }
            body = body.replace("u:", "ü").replace('v', 'ü');
        } else {
            StringBuilder rebuilt = new StringBuilder(token.length());
            int markCount = 0;
            for (int i = 0; i < token.length(); i++) {
                char ch = token.charAt(i);
                VowelTone vt = TONE_MAP.get(ch);
                if (vt != null) {
                    markCount++;
                    tone = vt.tone();
                    rebuilt.append(vt.base());
                } else {
                    rebuilt.append(ch);
                }
            }
            if (markCount > 1) {
                throw new LearningValidationException(
                        "PINYIN_MULTIPLE_TONES", "Multiple tone marks in syllable: " + token);
            }
            body = rebuilt.toString();
        }
        if (body.isEmpty() || !body.matches("^[a-zü]+$")) {
            throw new LearningValidationException(
                    "PINYIN_INVALID_CHARS", "Invalid characters in syllable: " + token);
        }
        boolean erhuaAttached = false;
        if (body.length() > 1 && body.endsWith("r") && !body.equals("er")) {
            erhuaAttached = true;
            body = body.substring(0, body.length() - 1);
        }
        return new Syllable(body, tone, erhuaAttached);
    }

    public static String normalizeGlossKey(String gloss) {
        if (gloss == null || gloss.isBlank()) {
            throw new LearningValidationException(
                    "GLOSS_EMPTY", "Gloss text must not be blank");
        }
        String nfc = Normalizer.normalize(gloss.trim(), Normalizer.Form.NFC);
        return nfc.replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }
}
