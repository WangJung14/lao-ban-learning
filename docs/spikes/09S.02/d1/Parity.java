import com.fasterxml.jackson.core.*;
import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.util.*;

public class Parity {
    static final int MAX = 262144, TOTAL = 33554432;
    static final long SAFE = 9007199254740991L;
    static final JsonFactory FACTORY = JsonFactory.builder()
        .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
        .streamReadConstraints(StreamReadConstraints.builder()
            .maxNestingDepth(34).maxStringLength(MAX).maxNumberLength(32).build()).build();

    static IllegalArgumentException bad() { return new IllegalArgumentException("REJECT"); }
    static String quote(String s) {
        if (!Normalizer.isNormalized(s, Normalizer.Form.NFC)) throw bad();
        StringBuilder b = new StringBuilder("\"");
        for (int i=0; i<s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isHighSurrogate(c)) {
                if (i+1>=s.length() || !Character.isLowSurrogate(s.charAt(i+1))) throw bad();
                b.append(c).append(s.charAt(++i)); continue;
            }
            if (Character.isLowSurrogate(c)) throw bad();
            switch(c) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\b' -> b.append("\\b");
                case '\f' -> b.append("\\f");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                default -> { if (c<32) b.append(String.format(Locale.ROOT,"\\u%04x",(int)c)); else b.append(c); }
            }
        }
        return b.append('"').toString();
    }
    static String value(JsonParser p, int depth) throws IOException {
        if (depth>32 || p.currentToken()==null) throw bad();
        return switch(p.currentToken()) {
            case VALUE_NULL -> "null";
            case VALUE_TRUE -> "true";
            case VALUE_FALSE -> "false";
            case VALUE_STRING -> quote(p.getText());
            case VALUE_NUMBER_INT -> {
                String raw=p.getText();
                if (raw.equals("-0") || !raw.matches("-?(0|[1-9][0-9]*)")) throw bad();
                long n=Long.parseLong(raw);
                if (n < -SAFE || n > SAFE) throw bad();
                yield Long.toString(n);
            }
            case START_ARRAY -> {
                List<String> items=new ArrayList<>();
                while(p.nextToken()!=JsonToken.END_ARRAY) items.add(value(p,depth+1));
                yield "["+String.join(",",items)+"]";
            }
            case START_OBJECT -> {
                TreeMap<String,String> fields=new TreeMap<>();
                while(p.nextToken()!=JsonToken.END_OBJECT) {
                    if(p.currentToken()!=JsonToken.FIELD_NAME) throw bad();
                    String k=p.getText();
                    quote(k);
                    if(fields.containsKey(k)) throw bad();
                    p.nextToken(); fields.put(k,value(p,depth+1));
                }
                List<String> items=new ArrayList<>();
                fields.forEach((k,v)->items.add(quote(k)+":"+v));
                yield "{"+String.join(",",items)+"}";
            }
            default -> throw bad();
        };
    }
    static byte[] parse(byte[] raw) throws IOException {
        if(raw.length>MAX) throw bad();
        String s=StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(raw)).toString();
        if(s.startsWith("\ufeff")) throw bad();
        try(JsonParser p=FACTORY.createParser(s)) {
            p.nextToken(); String v=value(p,0);
            if(p.nextToken()!=null) throw bad();
            return v.getBytes(StandardCharsets.UTF_8);
        }
    }
    static String hex(byte[] data) { return HexFormat.of().formatHex(data); }
    static String check(byte[] raw) throws Exception {
        try { return hex(MessageDigest.getInstance("SHA-256").digest(parse(raw))); }
        catch(IOException|IllegalArgumentException e) { return "REJECT"; }
    }
    public static void main(String[] args) throws Exception {
        Path root=Path.of(args[0]);
        try(var stream=Files.list(root.resolve("vectors"))) {
            for(Path p:stream.sorted().toList()) {
                String n=p.getFileName().toString();
                System.out.println(n.substring(0,n.length()-5)+" "+check(Files.readAllBytes(p)));
            }
        }
        Path records=root.resolve("records.ndjson");
        if(Files.size(records)>TOTAL) throw bad();
        MessageDigest hash=MessageDigest.getInstance("SHA-256"); int count=0;
        try(InputStream in=new BufferedInputStream(Files.newInputStream(records))) {
            ByteArrayOutputStream line=new ByteArrayOutputStream();
            for(int c;(c=in.read())!=-1;) {
                if(c==10) {
                    byte[] raw=line.toByteArray(), canonical=parse(raw);
                    if(!Arrays.equals(raw,canonical)) throw bad();
                    hash.update(canonical);hash.update((byte)10);count++;line.reset();
                } else { if(line.size()>=MAX)throw bad();line.write(c); }
            }
            if(line.size()!=0)throw bad();
        }
        System.out.println("RECORDS "+count+" "+hex(hash.digest()));
    }
}
