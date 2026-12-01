package com.laoban.identity;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("local | test")
@ConditionalOnProperty(name="identity.enabled", havingValue="true")
public class IdentityCrypto {
    private final byte[] key;
    private final SecureRandom random = new SecureRandom();
    public IdentityCrypto(@Value("${identity.otp-secret}") String secret) {
        key=secret.getBytes(StandardCharsets.UTF_8);
        if(key.length<32) throw new IllegalArgumentException("IDENTITY_OTP_SECRET must be at least 32 bytes");
    }
    public String opaqueToken(){
        byte[] bytes=new byte[32];random.nextBytes(bytes);
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
    public String otp(){ return String.format(Locale.ROOT,"%06d",random.nextInt(1_000_000)); }
    public String digest(String value) {
        try {
            Mac mac=Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key,"HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch(java.security.GeneralSecurityException e){ throw new IllegalStateException("HMAC unavailable",e); }
    }
    public boolean matches(String value,String hash){
        return MessageDigest.isEqual(digest(value).getBytes(StandardCharsets.US_ASCII),hash.getBytes(StandardCharsets.US_ASCII));
    }
    public static String email(String raw){return raw.strip().toLowerCase(Locale.ROOT);}
    public static boolean validPassword(String password){
        return password!=null && password.length()>=12 && password.getBytes(StandardCharsets.UTF_8).length<=72;
    }
}
