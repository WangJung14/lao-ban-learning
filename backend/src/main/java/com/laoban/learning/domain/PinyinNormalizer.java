package com.laoban.learning.domain;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 09G.01 Pinyin & reading normalization contract (PINYIN_CORE_V1), strictly separate from Catalog
 * SearchNormalizer. Uses a pinned legal Hanyu Pinyin orthographic syllable inventory, explicit
 * MARKED/NUMBERED notation modes, strict vowel tone-carrier rules, bounded independent
 * segmentation, and zero NFKC/search folding. Authoring and rubric validation only (no M1 typed
 * learner input feature).
 */
public final class PinyinNormalizer {
    public static final String VERSION = "PINYIN_CORE_V1";
    private static final int MAX_CODEPOINTS = 128;
    private static final int MAX_UTF8_BYTES = 512;
    private static final int MAX_SYLLABLES = 32;

    public enum NotationMode {
        MARKED,
        NUMBERED
    }

    public record Syllable(String base, int tone) {
        public String canonicalToken() {
            return base + ":" + tone;
        }
    }

    private record VowelTone(char base, int tone) {}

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

    // Complete pinned standard Hanyu Pinyin orthographic syllable inventory (09G.01 PN-P07).
    // Excludes nonstandard jü/qü/xü/yü and unsupported rare ê / syllabic nasals / attached erhua.
    private static final Set<String> LEGAL_SYLLABLES =
            Set.copyOf(
                    Arrays.asList(
                            "a", "ai", "an", "ang", "ao",
                            "ba", "bai", "ban", "bang", "bao", "bei", "ben", "beng", "bi", "bian",
                            "biao", "bie", "bin", "bing", "bo", "bu",
                            "ca", "cai", "can", "cang", "cao", "ce", "cen", "ceng", "cha", "chai",
                            "chan", "chang", "chao", "che", "chen", "cheng", "chi", "chong", "chou",
                            "chu", "chua", "chuai", "chuan", "chuang", "chui", "chun", "chuo", "ci",
                            "cong", "cou", "cu", "cuan", "cui", "cun", "cuo",
                            "da", "dai", "dan", "dang", "dao", "de", "dei", "den", "deng", "di",
                            "dia", "dian", "diao", "die", "ding", "diu", "dong", "dou", "du",
                            "duan", "dui", "dun", "duo",
                            "e", "ei", "en", "eng", "er",
                            "fa", "fan", "fang", "fei", "fen", "feng", "fo", "fou", "fu",
                            "ga", "gai", "gan", "gang", "gao", "ge", "gei", "gen", "geng", "gong",
                            "gou", "gu", "gua", "guai", "guan", "guang", "gui", "gun", "guo",
                            "ha", "hai", "han", "hang", "hao", "he", "hei", "hen", "heng", "hong",
                            "hou", "hu", "hua", "huai", "huan", "huang", "hui", "hun", "huo",
                            "ji", "jia", "jian", "jiang", "jiao", "jie", "jin", "jing", "jiong",
                            "jiu", "ju", "juan", "jue", "jun",
                            "ka", "kai", "kan", "kang", "kao", "ke", "kei", "ken", "keng", "kong",
                            "kou", "ku", "kua", "kuai", "kuan", "kuang", "kui", "kun", "kuo",
                            "la", "lai", "lan", "lang", "lao", "le", "lei", "leng", "li", "lia",
                            "lian", "liang", "liao", "lie", "lin", "ling", "liu", "lo", "long",
                            "lou", "lu", "luan", "lun", "luo", "lü", "lüe",
                            "ma", "mai", "man", "mang", "mao", "me", "mei", "men", "meng", "mi",
                            "mian", "miao", "mie", "min", "ming", "miu", "mo", "mou", "mu",
                            "na", "nai", "nan", "nang", "nao", "ne", "nei", "nen", "neng", "ni",
                            "nian", "niang", "niao", "nie", "nin", "ning", "niu", "nong", "nou",
                            "nu", "nuan", "nun", "nuo", "nü", "nüe",
                            "o", "ou",
                            "pa", "pai", "pan", "pang", "pao", "pei", "pen", "peng", "pi", "pian",
                            "piao", "pie", "pin", "ping", "po", "pou", "pu",
                            "qi", "qia", "qian", "qiang", "qiao", "qie", "qin", "qing", "qiong",
                            "qiu", "qu", "quan", "que", "qun",
                            "ran", "rang", "rao", "re", "ren", "reng", "ri", "rong", "rou", "ru",
                            "rua", "ruan", "rui", "run", "ruo",
                            "sa", "sai", "san", "sang", "sao", "se", "sen", "seng", "sha", "shai",
                            "shan", "shang", "shao", "she", "shei", "shen", "sheng", "shi", "shou",
                            "shu", "shua", "shuai", "shuan", "shuang", "shui", "shun", "shuo", "si",
                            "song", "sou", "su", "suan", "sui", "sun", "suo",
                            "ta", "tai", "tan", "tang", "tao", "te", "tei", "teng", "ti", "tian",
                            "tiao", "tie", "ting", "tong", "tou", "tu", "tuan", "tui", "tun", "tuo",
                            "wa", "wai", "wan", "wang", "wei", "wen", "weng", "wo", "wu",
                            "xi", "xia", "xian", "xiang", "xiao", "xie", "xin", "xing", "xiong",
                            "xiu", "xu", "xuan", "xue", "xun",
                            "ya", "yan", "yang", "yao", "ye", "yi", "yin", "ying", "yo", "yong",
                            "you", "yu", "yuan", "yue", "yun",
                            "za", "zai", "zan", "zang", "zao", "ze", "zei", "zen", "zeng", "zha",
                            "zhai", "zhan", "zhang", "zhao", "zhe", "zhei", "zhen", "zheng", "zhi",
                            "zhong", "zhou", "zhu", "zhua", "zhuai", "zhuan", "zhuang", "zhui",
                            "zhun", "zhuo", "zi", "zong", "zou", "zu", "zuan", "zui", "zun", "zuo"));

    private static final Set<String> NUMBERED_NL_ALIASES =
            Set.of("nv", "lv", "nve", "lve", "nu:", "lu:", "nu:e", "lu:e");

    private static final Set<Character> A_E_O_INITIALS = Set.of('a', 'e', 'o');

    private PinyinNormalizer() {}

    public static String canonicalKey(String raw, NotationMode mode) {
        List<Syllable> syllables = normalize(raw, mode);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < syllables.size(); i++) {
            if (i > 0) {
                out.append(' ');
            }
            out.append(syllables.get(i).canonicalToken());
        }
        return out.toString();
    }

    /**
     * Convenience wrapper for reviewed catalog display readings (always explicit MARKED notation).
     */
    public static String canonicalMarkedKey(String raw) {
        return canonicalKey(raw, NotationMode.MARKED);
    }

    public static List<Syllable> normalize(String raw, NotationMode mode) {
        if (mode == null) {
            throw new LearningValidationException(
                    "PINYIN_MODE_REQUIRED", "Explicit notationMode (MARKED or NUMBERED) is required");
        }
        if (raw == null || raw.isEmpty()) {
            throw new LearningValidationException("EMPTY", "Pinyin reading must not be empty");
        }
        validateRawBoundsAndScalars(raw);

        String trimmed = trimAsciiSpaces(raw);
        if (trimmed.isEmpty()) {
            throw new LearningValidationException(
                    "EMPTY", "Pinyin reading must not be whitespace only");
        }

        String nfc = Normalizer.normalize(trimmed, Normalizer.Form.NFC);
        String lowered = foldAsciiAndPinyinCase(nfc);
        validateAllowedCharacters(lowered, mode);

        List<String> groups = splitExplicitBoundaries(lowered);
        List<Syllable> all = new ArrayList<>();
        for (String group : groups) {
            if (mode == NotationMode.NUMBERED) {
                parseNumberedGroup(group, all);
            } else {
                parseMarkedGroup(group, all);
            }
            if (all.size() > MAX_SYLLABLES) {
                throw new LearningValidationException(
                        "INPUT_LIMIT", "Pinyin exceeds maximum 32 syllables");
            }
        }
        if (all.isEmpty()) {
            throw new LearningValidationException("EMPTY", "Pinyin reading has no valid syllables");
        }
        return List.copyOf(all);
    }

    private static void validateRawBoundsAndScalars(String raw) {
        if (raw.getBytes(StandardCharsets.UTF_8).length > MAX_UTF8_BYTES) {
            throw new LearningValidationException(
                    "INPUT_LIMIT", "Pinyin exceeds 512 UTF-8 bytes");
        }
        int cpCount = 0;
        for (int i = 0; i < raw.length(); ) {
            char ch = raw.charAt(i);
            if (Character.isHighSurrogate(ch)) {
                if (i + 1 >= raw.length() || !Character.isLowSurrogate(raw.charAt(i + 1))) {
                    throw new LearningValidationException(
                            "INVALID_SCALAR", "Unpaired high surrogate in Pinyin input");
                }
            } else if (Character.isLowSurrogate(ch)) {
                throw new LearningValidationException(
                        "INVALID_SCALAR", "Unpaired low surrogate in Pinyin input");
            }
            int cp = raw.codePointAt(i);
            cpCount++;
            if (cpCount > MAX_CODEPOINTS) {
                throw new LearningValidationException(
                        "INPUT_LIMIT", "Pinyin exceeds 128 codepoints");
            }
            if (Character.isISOControl(cp) || Character.getType(cp) == Character.FORMAT) {
                throw new LearningValidationException(
                        "INVALID_SCALAR", "Control or format character rejected in Pinyin input");
            }
            if (cp != ' ' && Character.isWhitespace(cp)) {
                throw new LearningValidationException(
                        "INVALID_CHAR", "Non-ASCII space whitespace rejected in Pinyin input");
            }
            i += Character.charCount(cp);
        }
    }

    private static String trimAsciiSpaces(String raw) {
        int start = 0;
        int end = raw.length();
        while (start < end && raw.charAt(start) == ' ') {
            start++;
        }
        while (end > start && raw.charAt(end - 1) == ' ') {
            end--;
        }
        return raw.substring(start, end);
    }

    private static String foldAsciiAndPinyinCase(String nfc) {
        StringBuilder sb = new StringBuilder(nfc.length());
        for (int i = 0; i < nfc.length(); i++) {
            char ch = nfc.charAt(i);
            sb.append(foldSingleChar(ch));
        }
        return sb.toString();
    }

    private static char foldSingleChar(char ch) {
        if (ch >= 'A' && ch <= 'Z') {
            return (char) (ch + 32);
        }
        return switch (ch) {
            case 'Ā' -> 'ā';
            case 'Á' -> 'á';
            case 'Ǎ' -> 'ǎ';
            case 'À' -> 'à';
            case 'Ē' -> 'ē';
            case 'É' -> 'é';
            case 'Ě' -> 'ě';
            case 'È' -> 'è';
            case 'Ī' -> 'ī';
            case 'Í' -> 'í';
            case 'Ǐ' -> 'ǐ';
            case 'Ì' -> 'ì';
            case 'Ō' -> 'ō';
            case 'Ó' -> 'ó';
            case 'Ǒ' -> 'ǒ';
            case 'Ò' -> 'ò';
            case 'Ū' -> 'ū';
            case 'Ú' -> 'ú';
            case 'Ǔ' -> 'ǔ';
            case 'Ù' -> 'ù';
            case 'Ü' -> 'ü';
            case 'Ǖ' -> 'ǖ';
            case 'Ǘ' -> 'ǘ';
            case 'Ǚ' -> 'ǚ';
            case 'Ǜ' -> 'ǜ';
            case 'Ê' -> 'ê';
            default -> ch;
        };
    }

    private static void validateAllowedCharacters(String text, NotationMode mode) {
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == 'ê') {
                throw new LearningValidationException(
                        "UNSUPPORTED_FORM", "Rare syllable ê is unsupported in PINYIN_CORE_V1");
            }
            if (ch == '\u0300' || ch == '\u0301' || ch == '\u0304' || ch == '\u030C') {
                // Any surviving combining tone mark after NFC means either a second tone mark
                // (e.g. mā́) or a mark on a non-vowel consonant (e.g. m̀ syllabic nasal).
                if (i > 0 && (text.charAt(i - 1) == 'm' || text.charAt(i - 1) == 'n')) {
                    throw new LearningValidationException(
                            "UNSUPPORTED_FORM",
                            "Syllabic nasal is unsupported in PINYIN_CORE_V1");
                }
                throw new LearningValidationException(
                        "INVALID_TONE_MARK", "Conflicting or unsupported combining tone mark");
            }
            if (ch == ' ' || ch == '\'' || ch == '\u2019') {
                continue;
            }
            if (ch >= 'a' && ch <= 'z') {
                continue;
            }
            if (ch == 'ü') {
                continue;
            }
            if (TONE_MAP.containsKey(ch)) {
                if (mode == NotationMode.NUMBERED) {
                    throw new LearningValidationException(
                            "MIXED_NOTATION", "Marked tone vowel rejected in NUMBERED mode");
                }
                continue;
            }
            if (ch >= '0' && ch <= '9') {
                if (mode == NotationMode.MARKED) {
                    throw new LearningValidationException(
                            "MIXED_NOTATION", "Numeric digit rejected in MARKED mode");
                }
                if (ch < '0' || ch > '5') {
                    throw new LearningValidationException(
                            "INVALID_TONE_NUMBER", "Tone number must be 0..5, got: " + ch);
                }
                continue;
            }
            if (ch == ':' && mode == NotationMode.NUMBERED) {
                continue;
            }
            throw new LearningValidationException(
                    "INVALID_CHAR", "Disallowed character in Pinyin input: U+" + Integer.toHexString(ch));
        }
    }

    private static List<String> splitExplicitBoundaries(String text) {
        List<String> groups = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean prevWasApostrophe = false;
        boolean prevWasSpace = false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == ' ') {
                if (prevWasApostrophe) {
                    throw new LearningValidationException(
                            "INVALID_BOUNDARY", "Trailing apostrophe before space");
                }
                if (!current.isEmpty()) {
                    groups.add(current.toString());
                    current.setLength(0);
                }
                prevWasSpace = true;
                continue;
            }
            if (ch == '\'' || ch == '\u2019') {
                if (current.isEmpty() || prevWasApostrophe || prevWasSpace) {
                    throw new LearningValidationException(
                            "INVALID_BOUNDARY", "Leading or empty apostrophe segment");
                }
                groups.add(current.toString());
                current.setLength(0);
                prevWasApostrophe = true;
                prevWasSpace = false;
                continue;
            }
            current.append(ch);
            prevWasApostrophe = false;
            prevWasSpace = false;
        }
        if (prevWasApostrophe) {
            throw new LearningValidationException("INVALID_BOUNDARY", "Trailing apostrophe");
        }
        if (!current.isEmpty()) {
            groups.add(current.toString());
        }
        return groups;
    }

    private static void parseNumberedGroup(String group, List<Syllable> out) {
        int start = 0;
        for (int i = 0; i < group.length(); i++) {
            char ch = group.charAt(i);
            if (ch >= '0' && ch <= '5') {
                if (i == start) {
                    throw new LearningValidationException(
                            "INVALID_TONE_NUMBER", "Duplicate or leading tone digit in: " + group);
                }
                String rawBase = group.substring(start, i);
                int tone = (ch == '5') ? 0 : (ch - '0');
                String canonicalBase = resolveNumberedBase(rawBase);
                out.add(new Syllable(canonicalBase, tone));
                start = i + 1;
            }
        }
        if (start < group.length()) {
            throw new LearningValidationException(
                    "INVALID_TONE_NUMBER", "Missing terminal tone number in NUMBERED mode: " + group);
        }
    }

    private static String resolveNumberedBase(String rawBase) {
        String candidate = rawBase;
        if (NUMBERED_NL_ALIASES.contains(rawBase)) {
            candidate = rawBase.replace("u:", "ü").replace('v', 'ü');
        } else if (rawBase.indexOf(':') >= 0 || rawBase.indexOf('v') >= 0) {
            throw new LearningValidationException(
                    "UNKNOWN_SYLLABLE",
                    "Alias v/u: is only permitted for standard n/l ü syllables: " + rawBase);
        }
        if (candidate.length() > 1 && candidate.endsWith("r") && !candidate.equals("er")) {
            String stem = candidate.substring(0, candidate.length() - 1);
            if (LEGAL_SYLLABLES.contains(stem)) {
                throw new LearningValidationException(
                        "UNSUPPORTED_FORM",
                        "Attached erhua suffix is unsupported in PINYIN_CORE_V1: " + rawBase);
            }
        }
        if (!LEGAL_SYLLABLES.contains(candidate)) {
            throw new LearningValidationException(
                    "UNKNOWN_SYLLABLE", "Syllable not in PINYIN_CORE_V1 inventory: " + rawBase);
        }
        return candidate;
    }

    private static void parseMarkedGroup(String group, List<Syllable> out) {
        if (group.indexOf('v') >= 0) {
            throw new LearningValidationException(
                    "INVALID_CHAR", "Keyboard alias 'v' is not permitted in MARKED mode");
        }
        // Check single-syllable attached erhua deterministically (e.g., huār -> UNSUPPORTED_FORM)
        if (isUnsupportedErhuaMarked(group)) {
            throw new LearningValidationException(
                    "UNSUPPORTED_FORM",
                    "Attached erhua suffix is unsupported in PINYIN_CORE_V1: " + group);
        }

        Map<Integer, List<List<Syllable>>> memo = new HashMap<>();
        List<List<Syllable>> parses = segmentMarked(group, 0, memo);
        if (parses.isEmpty()) {
            throw new LearningValidationException(
                    "UNKNOWN_SYLLABLE", "Cannot parse valid marked Pinyin syllables: " + group);
        }
        if (parses.size() > 1) {
            throw new LearningValidationException(
                    "AMBIGUOUS_SEGMENTATION",
                    "Ambiguous joined marked Pinyin requires explicit separator: " + group);
        }
        out.addAll(parses.get(0));
    }

    private static boolean isUnsupportedErhuaMarked(String token) {
        if (token.length() <= 2 || !token.endsWith("r")) {
            return false;
        }
        Syllable stem = tryParseMarkedSyllable(token.substring(0, token.length() - 1));
        return stem != null && !stem.base().equals("er");
    }

    private static List<List<Syllable>> segmentMarked(
            String group, int offset, Map<Integer, List<List<Syllable>>> memo) {
        if (offset == group.length()) {
            return List.of(List.of());
        }
        List<List<Syllable>> cached = memo.get(offset);
        if (cached != null) {
            return cached;
        }
        List<List<Syllable>> results = new ArrayList<>(2);
        int maxEnd = Math.min(group.length(), offset + 6);
        for (int end = offset + 1; end <= maxEnd; end++) {
            String slice = group.substring(offset, end);
            Syllable parsed = tryParseMarkedSyllable(slice);
            if (parsed == null) {
                continue;
            }
            // PN-P08: In joined marked spelling, a/e/o-initial syllable after another syllable
            // requires an explicit apostrophe or space separator.
            if (offset > 0 && A_E_O_INITIALS.contains(parsed.base().charAt(0))) {
                continue;
            }
            List<List<Syllable>> tailParses = segmentMarked(group, end, memo);
            for (List<Syllable> tail : tailParses) {
                List<Syllable> combined = new ArrayList<>(1 + tail.size());
                combined.add(parsed);
                combined.addAll(tail);
                results.add(combined);
                if (results.size() >= 2) {
                    memo.put(offset, results);
                    return results;
                }
            }
        }
        memo.put(offset, results);
        return results;
    }

    private static Syllable tryParseMarkedSyllable(String slice) {
        StringBuilder baseBuilder = new StringBuilder(slice.length());
        int tone = 0;
        int markPos = -1;
        for (int i = 0; i < slice.length(); i++) {
            char ch = slice.charAt(i);
            VowelTone vt = TONE_MAP.get(ch);
            if (vt != null) {
                if (markPos >= 0) {
                    return null;
                }
                markPos = i;
                tone = vt.tone();
                baseBuilder.append(vt.base());
            } else {
                baseBuilder.append(ch);
            }
        }
        String base = baseBuilder.toString();
        if (!LEGAL_SYLLABLES.contains(base)) {
            return null;
        }
        if (markPos >= 0) {
            int expectedCarrier = expectedToneCarrierIndex(base);
            if (markPos != expectedCarrier) {
                return null;
            }
        }
        return new Syllable(base, tone);
    }

    /**
     * Standard GB/T 16159 / 09G.01 PN-P04 tone-mark carrier rule:
     * a > e > o in 'ou' > last vowel (covering iu -> u, ui -> i, uo -> o).
     */
    private static int expectedToneCarrierIndex(String base) {
        int aIdx = base.indexOf('a');
        if (aIdx >= 0) {
            return aIdx;
        }
        int eIdx = base.indexOf('e');
        if (eIdx >= 0) {
            return eIdx;
        }
        int ouIdx = base.indexOf("ou");
        if (ouIdx >= 0) {
            return ouIdx;
        }
        for (int i = base.length() - 1; i >= 0; i--) {
            char ch = base.charAt(i);
            if (ch == 'i' || ch == 'o' || ch == 'u' || ch == 'ü') {
                return i;
            }
        }
        return -1;
    }

    public static String normalizeGlossKey(String gloss) {
        if (gloss == null || gloss.isBlank()) {
            throw new LearningValidationException("GLOSS_EMPTY", "Gloss text must not be blank");
        }
        String nfc = Normalizer.normalize(gloss.trim(), Normalizer.Form.NFC);
        return nfc.replaceAll("\\s+", " ").toLowerCase(java.util.Locale.ROOT);
    }
}
