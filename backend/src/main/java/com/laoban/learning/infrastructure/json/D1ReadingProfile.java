package com.laoban.learning.infrastructure.json;

import com.laoban.learning.domain.LearningValidationException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Port of CF03 marked segmentation and final/reading.mjs. Never changes PINYIN_CORE_V1. */
final class D1ReadingProfile {
    record Syllable(String base, int tone, boolean erhua) {}

    private static final Set<String> BASES = loadBases();
    private static final Pattern ALLOWED =
            Pattern.compile(
                    "^[a-zA-ZüÜāáǎàēéěèīíǐìōóǒòūúǔùǖǘǚǜĀÁǍÀĒÉĚÈĪÍǏÌŌÓǑÒŪÚǓÙǕǗǙǛ\\u0300\\u0301\\u0304\\u0308\\u030c"
                        + " '’]+$");

    private D1ReadingProfile() {}

    private static Set<String> loadBases() {
        try (var in = D1ReadingProfile.class.getResourceAsStream("/learning/d1-pinyin-bases.txt")) {
            if (in == null) throw new IllegalStateException("Missing pinned D1 inventory");
            return Set.copyOf(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList());
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read D1 inventory", e);
        }
    }

    static List<Syllable> contextual(String hanzi, String raw) {
        int[] chars = hanzi.codePoints().toArray();
        if (chars.length == 0
                || java.util.Arrays.stream(chars)
                        .anyMatch(
                                c -> Character.UnicodeScript.of(c) != Character.UnicodeScript.HAN))
            throw invalid("HANZI");
        List<Syllable> syllables;
        boolean attached = false;
        try {
            syllables = normalize(raw);
        } catch (LearningValidationException e) {
            if (!e.code().equals("INVALID")
                    || chars[chars.length - 1] != '儿'
                    || raw == null
                    || !raw.matches("(?iu).+r")
                    || raw.matches("(?iu).*[ '’]r$")) throw e;
            syllables = normalize(raw.substring(0, raw.length() - 1));
            attached = true;
            if (syllables.getLast().base().equals("er")) throw invalid("ERHUA_BASE");
        }
        if (syllables.size() + (attached ? 1 : 0) != chars.length) throw invalid("ALIGNMENT");
        if (!attached) return syllables;
        var result = new ArrayList<>(syllables);
        var last = result.removeLast();
        result.add(new Syllable(last.base(), last.tone(), true));
        return List.copyOf(result);
    }

    static boolean legal(String base) {
        return BASES.contains(base);
    }

    static List<Syllable> normalize(String raw) {
        if (raw == null
                || raw.codePointCount(0, raw.length()) > 128
                || !ALLOWED.matcher(raw).matches()) throw invalid("INVALID");
        String text =
                Normalizer.normalize(raw, Normalizer.Form.NFC)
                        .toLowerCase(Locale.ROOT)
                        .strip()
                        .replace('’', '\'');
        if (text.isEmpty()
                || text.startsWith("'")
                || text.endsWith("'")
                || text.contains("''")
                || text.contains(" '")
                || text.contains("' ")) throw invalid("INVALID");
        var result = new ArrayList<Syllable>();
        for (String group : text.split(" +|'")) {
            var parsed = parse(group, 0, new HashMap<>());
            if (parsed.size() != 1) throw invalid(parsed.isEmpty() ? "INVALID" : "AMBIGUOUS");
            result.addAll(parsed.getFirst());
            if (result.size() > 32) throw invalid("INVALID");
        }
        if (result.isEmpty()) throw invalid("INVALID");
        return List.copyOf(result);
    }

    // At most two results per suffix: enough to distinguish zero, unique and ambiguous.
    private static List<List<Syllable>> parse(
            String group, int offset, Map<Integer, List<List<Syllable>>> memo) {
        if (offset == group.length()) return List.of(List.of());
        if (memo.containsKey(offset)) return memo.get(offset);
        var out = new ArrayList<List<Syllable>>();
        String first =
                Normalizer.normalize(group.substring(offset, offset + 1), Normalizer.Form.NFD);
        if (offset > 0 && "aeo".indexOf(first.charAt(0)) >= 0) {
            memo.put(offset, List.of());
            return List.of();
        }
        for (int end = offset + 1; end <= Math.min(group.length(), offset + 8); end++) {
            var head = token(group.substring(offset, end));
            if (head == null) continue;
            for (var tail : parse(group, end, memo)) {
                var candidate = new ArrayList<Syllable>();
                candidate.add(head);
                candidate.addAll(tail);
                out.add(List.copyOf(candidate));
                if (out.size() == 2) {
                    memo.put(offset, out);
                    return out;
                }
            }
        }
        memo.put(offset, out);
        return out;
    }

    private static Syllable token(String raw) {
        String value = Normalizer.normalize(raw, Normalizer.Form.NFD);
        StringBuilder base = new StringBuilder();
        int tone = 0, carrier = -1;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c >= 'a' && c <= 'z') {
                base.append(c);
                continue;
            }
            if (c == '\u0308' && !base.isEmpty() && base.charAt(base.length() - 1) == 'u') {
                base.setCharAt(base.length() - 1, 'ü');
                continue;
            }
            int t =
                    switch (c) {
                        case '\u0304' -> 1;
                        case '\u0301' -> 2;
                        case '\u030c' -> 3;
                        case '\u0300' -> 4;
                        default -> 0;
                    };
            if (t == 0 || tone != 0 || base.isEmpty()) return null;
            tone = t;
            carrier = base.length() - 1;
        }
        String b = base.toString();
        if (!BASES.contains(b)) return null;
        int index = b.indexOf('a');
        if (index < 0) index = b.indexOf('e');
        if (index < 0 && b.contains("ou")) index = b.indexOf("ou");
        if (index < 0)
            for (int i = 0; i < b.length(); i++) if ("iouü".indexOf(b.charAt(i)) >= 0) index = i;
        if (tone != 0 && index != carrier) return null;
        return new Syllable(b, tone, false);
    }

    private static LearningValidationException invalid(String code) {
        return new LearningValidationException(code, "Invalid D1 contextual Pinyin");
    }
}
