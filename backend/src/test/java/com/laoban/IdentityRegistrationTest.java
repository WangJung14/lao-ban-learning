package com.laoban;

import java.util.UUID;
import java.util.Map;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.regex.Pattern;
import com.laoban.identity.domain.IdentityPolicy;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.mockito.ArgumentCaptor;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers
@SpringBootTest(properties={"identity.enabled=true","identity.otp-secret=synthetic-test-key-not-for-production-123","identity.jwt-secret=synthetic-jwt-key-distinct-from-otp-456"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class IdentityRegistrationTest {
    @Container static final PostgreSQLContainer<?> db=new PostgreSQLContainer<>("postgres:17-alpine");
    @DynamicPropertySource static void config(DynamicPropertyRegistry r){
        r.add("DB_URL",db::getJdbcUrl);r.add("DB_USERNAME",db::getUsername);r.add("DB_PASSWORD",db::getPassword);
    }
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean JavaMailSender mail;
    @Autowired ObjectMapper json;
    static final String PASSWORD="Strong-Test-123!";
    record Signup(String email,String username,String token,String otp){}
    String email(){return UUID.randomUUID()+"@example.test";}
    String username(){return "user_"+UUID.randomUUID().toString().replace("-","").substring(0,20);}
    Map<String,String> body(String email,String username){return Map.of("email",email,"username",username,"fullName","Nguyễn Văn An","password",PASSWORD);}
    String call(String path,Map<String,String> body,int status)throws Exception{
        return mvc.perform(post("/api/v1/auth/"+path).contentType("application/json").content(json.writeValueAsString(body)))
            .andExpect(status().is(status)).andReturn().getResponse().getContentAsString();
    }
    Signup start(String email,String username)throws Exception{
        clearInvocations(mail);
        String token=json.readTree(call("register",body(email,username),202)).get("registrationToken").asText();
        assertThat(token).matches("[A-Za-z0-9_-]{43}");
        ArgumentCaptor<SimpleMailMessage> message=ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail).send(message.capture());
        var match=Pattern.compile("[0-9]{6}").matcher(message.getValue().getText());
        assertThat(match.find()).isTrue();
        return new Signup(email,username,token,match.group());
    }
    void activate(Signup signup,String token,String otp,int status)throws Exception{
        call("verify-email",Map.of("email",signup.email(),"registrationToken",token,"otp",otp),status);
    }
    @Test void registrationActivationAndReplay()throws Exception{
        var signup=start(email(),username());
        assertThat(jdbc.queryForObject("SELECT status FROM identity_users WHERE email=?",String.class,signup.email())).isEqualTo("PENDING_VERIFICATION");
        assertThat(jdbc.queryForObject("SELECT password_hash IS NULL AND username IS NULL FROM identity_users WHERE email=?",Boolean.class,signup.email())).isTrue();
        assertThat(jdbc.queryForObject("SELECT otp_hash FROM identity_otp_challenges WHERE user_id=(SELECT id FROM identity_users WHERE email=?)",String.class,signup.email())).hasSize(64).isNotEqualTo(signup.otp());
        assertThat(jdbc.queryForObject("SELECT password_hash FROM identity_pending_registrations WHERE user_id=(SELECT id FROM identity_users WHERE email=?)",String.class,signup.email())).startsWith("$2").isNotEqualTo(PASSWORD);
        assertThat(jdbc.queryForObject("SELECT token_hash FROM identity_pending_registrations WHERE user_id=(SELECT id FROM identity_users WHERE email=?)",String.class,signup.email())).hasSize(64).isNotEqualTo(signup.token());
        call("login",Map.of("email",signup.email(),"password",PASSWORD),401);
        activate(signup,signup.token(),signup.otp(),204);
        assertThat(jdbc.queryForObject("SELECT status FROM identity_users WHERE email=?",String.class,signup.email())).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("SELECT password_hash FROM identity_users WHERE email=?",String.class,signup.email())).startsWith("$2");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM identity_pending_registrations WHERE user_id=(SELECT id FROM identity_users WHERE email=?)",Long.class,signup.email())).isZero();
        String access=json.readTree(call("login",Map.of("email",signup.email(),"password",PASSWORD),200)).get("accessToken").asText();
        mvc.perform(get("/api/v1/me").header("Authorization","Bearer "+access)).andExpect(status().isOk())
            .andExpect(jsonPath("$.username").value(signup.username())).andExpect(jsonPath("$.fullName").value("Nguyễn Văn An"));
        activate(signup,signup.token(),signup.otp(),400);
    }
    @Test void resendCooldownAndWrongAttemptsPersist()throws Exception{
        var signup=start(email(),username());
        clearInvocations(mail);
        call("verify-email/resend",Map.of("email",signup.email(),"registrationToken",signup.token()),202);
        verifyNoInteractions(mail);
        String wrong=signup.otp().equals("000000")?"000001":"000000";
        for(int i=0;i<5;i++)activate(signup,signup.token(),wrong,400);
        activate(signup,signup.token(),signup.otp(),400);
        assertThat(jdbc.queryForObject("SELECT failed_attempts FROM identity_otp_challenges WHERE user_id=(SELECT id FROM identity_users WHERE email=?)",Integer.class,signup.email())).isEqualTo(5);
    }
    @Test void expiredOtpAndInvalidEmail()throws Exception{
        var signup=start(email(),username());
        jdbc.update("UPDATE identity_otp_challenges SET expires_at=now()-interval '1 second' WHERE user_id=(SELECT id FROM identity_users WHERE email=?)",signup.email());
        activate(signup,signup.token(),signup.otp(),400);
        call("register",body("invalid",username()),400);
    }
    @Test void passwordByteLimit(){
        assertThat(IdentityPolicy.validPassword("a".repeat(72))).isTrue();
        assertThat(IdentityPolicy.validPassword("中".repeat(25))).isFalse();
        assertThat(IdentityPolicy.validPassword("too-short")).isFalse();
    }
    @Test void allRegistrationFieldsRequiredAndValidated()throws Exception{
        clearInvocations(mail);
        for(String field:java.util.List.of("username","email","password","fullName")){
            var payload=new java.util.HashMap<>(body(email(),username()));
            payload.remove(field);call("register",payload,400);
        }
        call("register",body(email(),"bad user!"),400);
        var payload=new java.util.HashMap<>(body(email(),username()));payload.put("password","中".repeat(25));call("register",payload,400);
        verifyNoInteractions(mail);
    }
    @Test void registrationTokenBindsProofAndSuppressedSignupCannotOverwrite()throws Exception{
        var signup=start(email(),username());
        clearInvocations(mail);
        var attacker=new java.util.HashMap<>(body(signup.email(),username()));attacker.put("password","Attacker-Test-123!");
        String fake=json.readTree(call("register",attacker,202)).get("registrationToken").asText();
        verifyNoInteractions(mail);
        activate(signup,fake,signup.otp(),400);
        activate(signup,signup.token(),signup.otp(),204);
        call("login",Map.of("email",signup.email(),"password","Attacker-Test-123!"),401);
        call("login",Map.of("email",signup.email(),"password",PASSWORD),200);
    }
    @Test void duplicateUsernameRejectedCaseInsensitivelyAtActivation()throws Exception{
        String name=username();
        var first=start(email(),name.toUpperCase(java.util.Locale.ROOT));
        activate(first,first.token(),first.otp(),204);
        var second=start(email(),name);
        activate(second,second.token(),second.otp(),409);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM identity_users WHERE username=?",Long.class,name)).isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT status FROM identity_users WHERE email=?",String.class,second.email())).isEqualTo("PENDING_VERIFICATION");
        assertThat(jdbc.queryForObject("SELECT consumed_at IS NULL FROM identity_otp_challenges WHERE user_id=(SELECT id FROM identity_users WHERE email=?)",Boolean.class,second.email())).isTrue();
    }
    @Test void expiredRegistrationTokenCannotActivate()throws Exception{
        var signup=start(email(),username());
        jdbc.update("UPDATE identity_pending_registrations SET expires_at=now()-interval '1 second' WHERE user_id=(SELECT id FROM identity_users WHERE email=?)",signup.email());
        activate(signup,signup.token(),signup.otp(),400);
    }
}
