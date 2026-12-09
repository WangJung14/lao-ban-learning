package research.cf05;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.security.keystore.KeyInfo;
import android.os.Build;
import android.os.SystemClock;
import java.security.*;
import java.security.spec.ECGenParameterSpec;
import java.util.UUID;
/** Disposable native experiment. Never invoked by production mobile. */
public final class NativeProbe {
 private static final String PROCESS = UUID.randomUUID().toString();
 private static final String ALIAS = "laoban.cf05.research";
 public static KeyPair generate() throws Exception {
  KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
  if(store.containsAlias(ALIAS))throw new IllegalStateException("cleanup required");
  KeyPairGenerator generator=KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC,"AndroidKeyStore");
  generator.initialize(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_SIGN|KeyProperties.PURPOSE_VERIFY)
    .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1")).setDigests(KeyProperties.DIGEST_SHA256).build());
  KeyPair pair=generator.generateKeyPair();
  if(pair.getPrivate().getEncoded()!=null)throw new SecurityException("exportable");
  KeyInfo info=KeyFactory.getInstance(pair.getPrivate().getAlgorithm(),"AndroidKeyStore").getKeySpec(pair.getPrivate(),KeyInfo.class);
  if(!info.isInsideSecureHardware())throw new SecurityException("hardware required");
  return pair;
 }
 public static byte[] prove(byte[] message) throws Exception {
  KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
  PrivateKey key=(PrivateKey)store.getKey(ALIAS,null);if(key==null)throw new SecurityException("missing key");
  Signature signature=Signature.getInstance("SHA256withECDSA");signature.initSign(key);signature.update(message);return signature.sign();
 }
 public static long monotonicMillis(){return SystemClock.elapsedRealtime();}
 public static String continuity(){return PROCESS;} // no boot identity claim, restart requires reconnect
 public static void cleanup()throws Exception{KeyStore s=KeyStore.getInstance("AndroidKeyStore");s.load(null);s.deleteEntry(ALIAS);}
}
