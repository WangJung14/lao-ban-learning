import java.nio.file.*;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
public class VerifyCrypto {
 static boolean verify(String algo,PublicKey key,byte[] data,byte[] signature)throws Exception{
   Signature s=Signature.getInstance(algo);s.initVerify(key);s.update(data);return s.verify(signature);
 }
 public static void main(String[] args)throws Exception{
   Path p=Path.of(args[0]);int pass=0;
   for(String name:new String[]{"descriptor","grant","device"}){
     boolean ec=name.equals("device");
     PublicKey key=KeyFactory.getInstance(ec?"EC":"Ed25519").generatePublic(new X509EncodedKeySpec(Files.readAllBytes(p.resolve(name+".der"))));
     byte[] msg=Files.readAllBytes(p.resolve(name+".msg")),sig=Files.readAllBytes(p.resolve(name+".sig"));
     String algo=ec?"SHA256withECDSA":"Ed25519";
     if(!verify(algo,key,msg,sig))throw new AssertionError("valid "+name);
     msg[msg.length-1]^=1;
     if(verify(algo,key,msg,sig))throw new AssertionError("tampered "+name);
     pass++;
   }
   System.out.println("{\"status\":\"PASS\",\"signatures\":"+pass+",\"negative\":"+pass+",\"scope\":\"host Java public vector interop\"}");
 }
}
