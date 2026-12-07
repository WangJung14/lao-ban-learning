import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
public class ConfigParity {
 static String quote(String s) { if(!s.matches("[A-Za-z0-9._-]+")) throw new IllegalArgumentException("restricted config"); return "\"" + s + "\""; }
 static String canonical(Object v) { if(v instanceof String s) return quote(s); if(v instanceof Boolean || v instanceof Integer) return v.toString(); if(v instanceof List<?> l) return "["+String.join(",", l.stream().map(ConfigParity::canonical).toList())+"]"; if(v instanceof Map<?,?> m) { var sorted=new TreeMap<String,Object>(); for(var e:m.entrySet()) sorted.put((String)e.getKey(),e.getValue()); var fields=new ArrayList<String>(); sorted.forEach((k,x)->fields.add(quote(k)+":"+canonical(x))); return "{"+String.join(",",fields)+"}"; } throw new IllegalArgumentException("unsupported"); }
 static String digest(String s) throws Exception { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8))); }
 public static void main(String[] args) throws Exception {
 var weights=List.of("0.212","1.2931","2.3065","8.2956","6.4133","0.8334","3.0194","0.001","1.8722","0.1666","0.796","1.4835","0.0614","0.2629","1.6483","0.6014","1.8729","0.5425","0.0912","0.0658","0.1542");
 var config=Map.of("weights",weights,"requestRetention","0.9","enableFuzz",false,"enableShortTerm",true,"learningSteps",List.of("1m","10m"),"relearningSteps",List.of("10m"),"maximumInterval",36500);
 System.out.println("{\"configDigest\":\""+digest(canonical(config))+"\",\"weightsDigest\":\""+digest(canonical(weights))+"\"}");
 }
}
