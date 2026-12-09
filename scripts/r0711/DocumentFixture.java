import com.laoban.catalog.domain.DictionaryRanking;
import com.laoban.catalog.domain.DictionaryRanking.SearchKey;
import com.laoban.catalog.infrastructure.search.DictionaryIndexDocument;
import com.laoban.catalog.infrastructure.search.DictionaryIndexDocument.EntityType;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.io.*;

/** Test-only wire exporter. Receives R07.10 fixture rows, never accesses a DB. */
public class DocumentFixture {
    static final UUID RELEASE = UUID.fromString("00000000-0000-4000-8000-000000000100");
    static final UUID OTHER = UUID.fromString("00000000-0000-4000-8000-000000000101");
    static final UUID LEVEL = UUID.fromString("00000000-0000-4000-8000-000000000200");
    static final UUID T1 = UUID.fromString("00000000-0000-4000-8000-000000000301");
    static final UUID T2 = UUID.fromString("00000000-0000-4000-8000-000000000302");
    static final String DIGEST = "a".repeat(64);
    static final List<SearchKey> KEYS = List.of(new SearchKey("HANZI_SIMPLIFIED", "学习"));

    static String quote(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"")
            .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t") + "\"";
    }
    static String json(Object value) {
        if (value instanceof String s) return quote(s);
        if (value instanceof Integer i) return i.toString();
        if (value instanceof List<?> l) return "[" + String.join(",", l.stream().map(DocumentFixture::json).toList()) + "]";
        if (value instanceof Map<?,?> m) {
            return "{" + String.join(",", m.entrySet().stream()
                .map(e -> quote((String)e.getKey()) + ":" + json(e.getValue())).toList()) + "}";
        }
        throw new IllegalArgumentException("Unsupported fixture value");
    }
    static void reject(Runnable fn) {
        try { fn.run(); } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("Invalid input accepted");
    }
    static void selfTest() {
        var entity = UUID.fromString("00000000-0000-4000-8000-000000000001");
        var first = DictionaryIndexDocument.create(RELEASE, DIGEST, LEVEL, EntityType.WORD, entity, 1,
            List.of(T2,T1,T2), List.of(KEYS.getFirst(), KEYS.getFirst()));
        var second = DictionaryIndexDocument.create(RELEASE, DIGEST, LEVEL, EntityType.WORD, entity, 1,
            List.of(T1,T2), KEYS);
        if (!first.equals(second) || !first.source().get("topic").equals(List.of(T1.toString(),T2.toString())))
            throw new AssertionError("Non deterministic canonical document");
        if (first.id().equals(DictionaryIndexDocument.create(RELEASE,DIGEST,LEVEL,EntityType.CHARACTER,
            entity,1,List.of(),KEYS).id())) throw new AssertionError("Identity collision");
        if (first.id().equals(DictionaryIndexDocument.create(RELEASE,DIGEST,LEVEL,EntityType.WORD,
            entity,2,List.of(),KEYS).id())) throw new AssertionError("Revision collision");
        reject(() -> DictionaryIndexDocument.create(RELEASE,"bad",LEVEL,EntityType.WORD,entity,1,List.of(),KEYS));
        reject(() -> DictionaryIndexDocument.create(RELEASE,DIGEST,LEVEL,EntityType.WORD,entity,0,List.of(),KEYS));
        reject(() -> DictionaryIndexDocument.create(RELEASE,DIGEST,LEVEL,EntityType.WORD,entity,1,List.of(),List.of()));
        reject(() -> DictionaryIndexDocument.create(RELEASE,DIGEST,LEVEL,EntityType.WORD,entity,1,List.of(),
            List.of(new SearchKey("UNKNOWN","a"))));
        reject(() -> DictionaryIndexDocument.create(RELEASE,DIGEST,LEVEL,EntityType.WORD,entity,1,List.of(),
            List.of(new SearchKey("HANZI_SIMPLIFIED","学".repeat(11000)))));
        reject(() -> DictionaryIndexDocument.create(RELEASE,DIGEST,LEVEL,EntityType.WORD,entity,1,List.of(),
            List.of(KEYS.getFirst(),new SearchKey("HANZI_SIMPLIFIED","学"))));
    }
    public static void main(String[] args) throws Exception {
        selfTest();
        try (var in = new BufferedReader(new InputStreamReader(System.in,StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) {
                String[] f = line.split("\t",-1);
                if (!f[0].equals("D")) continue;
                if (f.length != 11) throw new AssertionError("Invalid fixture row");
                List<SearchKey> keys = new ArrayList<>();
                for(int i=0;i<5;i++) if (!f[i+6].isEmpty()) {
                    for(String encoded:f[i+6].split(",")) {
                        keys.add(new SearchKey(DictionaryIndexDocument.CHANNELS.get(i),
                            new String(Base64.getDecoder().decode(encoded),StandardCharsets.UTF_8)));
                    }
                }
                var doc = DictionaryIndexDocument.create(f[3].equals("a")?RELEASE:OTHER,f[4],LEVEL,
                    EntityType.valueOf(f[2]),UUID.fromString(f[1]),1,
                    List.of(f[5].equals("t1")?T1:T2),keys);
                System.out.println(json(Map.of("id",doc.id(),"source",doc.source())));
            }
        }
    }
}
