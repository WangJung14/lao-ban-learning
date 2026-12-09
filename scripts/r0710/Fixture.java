import com.laoban.catalog.domain.DictionaryRanking;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Collectors;

/** Synthetic only. Uses the production Java normalizer AND independent Java match oracle. */
public class Fixture {
    record Doc(String id, String type, String release, String digest, String topic,
               String han, String trad, List<String> py, List<String> vi) {}
    record Case(String name, String query, String type, String topic) {}
    record Hit(String id, String type, int rank) {}
    static final String[] CHANNELS = {"HANZI_SIMPLIFIED","HANZI_TRADITIONAL","PINYIN_PLAIN","PINYIN_TONE","VI"};
    static final String DIGEST = "a".repeat(64);
    static String b64(String s) {
        return Base64.getEncoder().encodeToString(s.getBytes(StandardCharsets.UTF_8));
    }
    static String id(int n) {
        return String.format(Locale.ROOT, "00000000-0000-4000-8000-%012d", n);
    }
    static void emit(String... fields) { System.out.println(String.join("\t", fields)); }
    public static void main(String[] args) {
        int words = Integer.parseInt(args[0]);
        if (words != 504 && words != 10000 && words != 50000) throw new IllegalArgumentException();
        List<Doc> docs = new ArrayList<>();
        for (int i = 0; i < words; i++) {
            String han = i == 0 ? "学习" : i == 1 ? "学" : "词" + i;
            String trad = i == 0 ? "學習" : i == 1 ? "學" : null;
            List<String> py = i < 2 ? List.of(i == 0 ? "xué xí" : "xué") :
                i % 7 == 0 ? List.of("mǎ", "má") : List.of("ma");
            List<String> vi = i == 0 ? List.of("học tập", "literal * ? \\ text") :
                i == 1 ? List.of("học", "needle unique") :
                List.of(i % 3 == 0 ? "common a " + i : "a common " + i);
            docs.add(new Doc(id(i+1), "WORD", "a", DIGEST, i % 2 == 0 ? "t1" : "t2", han, trad, py, vi));
        }
        for (int i = 0; i < Math.max(5, words / 10); i++) {
            docs.add(new Doc(id(i+1), "CHARACTER", "a", DIGEST, "t1",
                i == 0 ? "学" : "字" + i, i == 0 ? "學" : null,
                List.of(i == 0 ? "xué" : "zì"), List.of("a common")));
        }
        // Same stable ID across releases and wrong-digest documents must never leak.
        docs.add(new Doc(id(1),"WORD","b",DIGEST,"t1","学",null,List.of("xué"),List.of("common")));
        docs.add(new Doc(id(words+1),"WORD","a","b".repeat(64),"t1","学",null,List.of("xué"),List.of("common")));
        for (Doc d : docs) {
            var keys = DictionaryRanking.indexKeys(d.han(),d.trad(),d.py(),d.vi());
            List<String> row = new ArrayList<>(List.of("D",d.id(),d.type(),d.release(),d.digest(),d.topic()));
            for (String ch : CHANNELS) row.add(keys.stream().filter(k -> k.channel().equals(ch))
                .map(k -> b64(k.value())).collect(Collectors.joining(",")));
            emit(row.toArray(String[]::new));
        }
        List<Case> cases = List.of(new Case("selective","needle unique","ALL",""),
            new Case("broad","common","ALL",""), new Case("single","a","ALL",""),
            new Case("missing","zznotfoundzz","ALL",""), new Case("han","学","ALL",""),
            new Case("traditional","學","ALL",""), new Case("tone","xue2","ALL",""),
            new Case("marked","mǎ","ALL",""), new Case("vi","HỌC","ALL",""),
            new Case("literal-star","*","ALL",""), new Case("literal-question","?","ALL",""),
            new Case("literal-slash","\\","ALL",""), new Case("topic","common","WORD","t1"),
            new Case("character","a","CHARACTER",""));
        for (Case c : cases) {
            var q = DictionaryRanking.prepare(c.query());
            var k = q.keys();
            emit("Q", c.name(), c.type(), c.topic(), b64(k.hanzi()), b64(k.hanzi()),
                b64(k.plainPinyin()), b64(k.tonePinyin()), b64(k.vietnamese()));
            List<Hit> hits = new ArrayList<>();
            for (Doc d : docs) {
                if (!d.release().equals("a") || !d.digest().equals(DIGEST)
                    || (!c.type().equals("ALL") && !c.type().equals(d.type()))
                    || (!c.topic().isEmpty() && !c.topic().equals(d.topic()))) continue;
                var m = q.match(d.han(),d.trad(),d.py(),d.vi());
                if (m.score() > 0) hits.add(new Hit(d.id(),d.type(),2*m.score()+(m.simplified()?1:0)));
            }
            hits.sort(Comparator.comparingInt(Hit::rank).reversed()
                .thenComparing(Hit::type,Comparator.reverseOrder()).thenComparing(Hit::id));
            for (Hit h : hits) emit("H",c.name(),h.id(),h.type(),Integer.toString(h.rank()));
        }
    }
}
