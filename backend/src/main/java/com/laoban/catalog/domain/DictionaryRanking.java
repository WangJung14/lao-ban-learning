package com.laoban.catalog.domain;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

public final class DictionaryRanking {
    private DictionaryRanking() {}

    public record Match(int score, String type, boolean simplified) {}

    private record Pinyin(String plain, String marked, boolean explicit) {}

    private static final Pattern NUMBERED = Pattern.compile("([a-zü]+)([0-5])");
    // Standard Mandarin syllables, not arbitrary digit removal. Erhua is handled
    // as a literal suffix in marked/plain queries, not an independent syllable.
    private static final Set<String> SYLLABLES =
            Set.copyOf(
                    Arrays.asList(
                            ("""
a ai an ang ao ba bai ban bang bao bei ben beng bi bian biao bie bin bing bo bu
ca cai can cang cao ce cen ceng cha chai chan chang chao che chen cheng chi chong chou chu chua chuai chuan chuang chui chun chuo ci cong cou cu cuan cui cun cuo
da dai dan dang dao de dei den deng di dia dian diao die ding diu dong dou du duan dui dun duo e ei en eng er
fa fan fang fei fen feng fo fou fu ga gai gan gang gao ge gei gen geng gong gou gu gua guai guan guang gui gun guo
ha hai han hang hao he hei hen heng hong hou hu hua huai huan huang hui hun huo
ji jia jian jiang jiao jie jin jing jiong jiu ju juan jue jun
ka kai kan kang kao ke ken keng kong kou ku kua kuai kuan kuang kui kun kuo
la lai lan lang lao le lei leng li lia lian liang liao lie lin ling liu lo long lou lu luan lun luo lü lüe
ma mai man mang mao me mei men meng mi mian miao mie min ming miu mo mou mu
na nai nan nang nao ne nei nen neng ng ni nian niang niao nie nin ning niu nong nou nu nuan nuo nü nüe
o ou pa pai pan pang pao pei pen peng pi pian piao pie pin ping po pou pu
qi qia qian qiang qiao qie qin qing qiong qiu qu quan que qun
ran rang rao re ren reng ri rong rou ru rua ruan rui run ruo
sa sai san sang sao se sen seng sha shai shan shang shao she shei shen sheng shi shou shu shua shuai shuan shuang shui shun shuo si song sou su suan sui sun suo
ta tai tan tang tao te teng ti tian tiao tie ting tong tou tu tuan tui tun tuo
wa wai wan wang wei wen weng wo wu xi xia xian xiang xiao xie xin xing xiong xiu xu xuan xue xun
ya yan yang yao ye yi yin ying yo yong you yu yuan yue yun
za zai zan zang zao ze zei zen zeng zha zhai zhan zhang zhao zhe zhei zhen zheng zhi zhong zhou zhu zhua zhuai zhuan zhuang zhui zhun zhuo zi zong zou zu zuan zui zun zuo
""")
                                    .strip()
                                    .split("\\s+")));

    private static String nfc(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFC);
    }

    public static String vietnamese(String s) {
        return SearchNormalizer.normalize(s).replaceAll("\\s+", " ");
    }

    private static String tone(String syllable, int number) {
        if (number == 0 || number == 5) return syllable;
        int at = syllable.indexOf('a');
        if (at < 0) at = syllable.indexOf('e');
        if (at < 0) at = syllable.indexOf("ou");
        if (at < 0)
            for (int i = syllable.length() - 1; i >= 0; i--)
                if ("aeiouü".indexOf(syllable.charAt(i)) >= 0) {
                    at = i;
                    break;
                }
        if (at < 0) return syllable;
        char mark =
                switch (number) {
                    case 1 -> '\u0304';
                    case 2 -> '\u0301';
                    case 3 -> '\u030c';
                    default -> '\u0300';
                };
        return nfc(syllable.substring(0, at + 1) + mark + syllable.substring(at + 1));
    }

    private static Pinyin pinyin(String input) {
        String key =
                nfc(input)
                        .toLowerCase(Locale.ROOT)
                        .replace("u:", "ü")
                        .replace('v', 'ü')
                        .replaceAll("[\\s'’]+", "");
        String marked = key;
        boolean explicit = false;
        if (key.matches(".*[0-9].*")) {
            var matcher = NUMBERED.matcher(key);
            int end = 0;
            StringBuilder out = new StringBuilder();
            boolean valid = true;
            while (matcher.find()) {
                if (matcher.start() != end || !SYLLABLES.contains(matcher.group(1))) {
                    valid = false;
                    break;
                }
                out.append(tone(matcher.group(1), Integer.parseInt(matcher.group(2))));
                end = matcher.end();
            }
            if (valid && end == key.length() && end > 0) {
                marked = out.toString();
                explicit = true;
            }
        }
        String decomposed = Normalizer.normalize(marked, Normalizer.Form.NFD);
        explicit |= decomposed.matches("(?s).*[\u0300\u0301\u0304\u030c].*");
        String plain = nfc(decomposed.replaceAll("[\u0300\u0301\u0304\u030c]", ""));
        return new Pinyin(plain, marked, explicit);
    }

    private static Match literal(
            String q,
            String value,
            int exact,
            int prefix,
            int contains,
            String name,
            boolean simplified) {
        if (q.isEmpty() || value == null || value.isEmpty()) return new Match(0, "NONE", false);
        if (value.equals(q)) return new Match(exact, name + "_EXACT", simplified);
        if (value.startsWith(q)) return new Match(prefix, name + "_PREFIX", simplified);
        if (contains > 0 && value.contains(q))
            return new Match(contains, name + "_CONTAINS", simplified);
        return new Match(0, "NONE", false);
    }

    private static Match best(Match a, Match b) {
        return b.score() > a.score()
                        || (b.score() == a.score() && b.simplified() && !a.simplified())
                ? b
                : a;
    }

    public static Query prepare(String keyword) {
        return new Query(keyword);
    }

    public static Match match(
            String keyword,
            String hanzi,
            String traditional,
            List<String> readings,
            List<String> meanings) {
        return prepare(keyword).match(hanzi, traditional, readings, meanings);
    }

    /** Request-local normalized keys; no shared cache of mutable public authorization. */
    public static final class Query {
        private final String han, vi;
        private final Pinyin py;
        private final boolean browse;

        private Query(String keyword) {
            browse = keyword.isBlank();
            han = nfc(keyword);
            vi = vietnamese(han);
            py = pinyin(han);
        }

        public Match match(
                String hanzi, String traditional, List<String> readings, List<String> meanings) {
            if (browse) return new Match(1, "BROWSE", false);
            Match result = literal(han, nfc(hanzi), 1000, 800, 600, "HANZI", true);
            result =
                    best(
                            result,
                            literal(
                                    han,
                                    traditional == null ? null : nfc(traditional),
                                    1000,
                                    800,
                                    600,
                                    "HANZI",
                                    false));
            if (result.score() == 1000) return result;
            for (String reading : readings) {
                Pinyin target = pinyin(reading);
                if (py.explicit())
                    result =
                            best(
                                    result,
                                    literal(
                                            py.marked(),
                                            target.marked(),
                                            950,
                                            750,
                                            0,
                                            "PINYIN_TONE",
                                            false));
                Match plain =
                        literal(py.plain(), target.plain(), 900, 700, 550, "PINYIN_PLAIN", false);
                if (plain.type().equals("PINYIN_PLAIN_CONTAINS"))
                    plain = new Match(plain.score(), "PINYIN_CONTAINS", false);
                result = best(result, plain);
            }
            for (String meaning : meanings)
                result = best(result, literal(vi, vietnamese(meaning), 850, 650, 500, "VI", false));
            return result;
        }
    }
}
