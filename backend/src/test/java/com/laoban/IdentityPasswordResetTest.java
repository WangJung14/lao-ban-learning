package com.laoban;

import com.fasterxml.jackson.databind.*;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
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
class IdentityPasswordResetTest {
    @Container static final PostgreSQLContainer<?> db=new PostgreSQLContainer<>("postgres:17-alpine");
    @DynamicPropertySource static void config(DynamicPropertyRegistry r){
        r.add("DB_URL",db::getJdbcUrl);r.add("DB_USERNAME",db::getUsername);r.add("DB_PASSWORD",db::getPassword);
    }
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @MockitoBean JavaMailSender mail;
    String create(){
        String email=UUID.randomUUID()+"@example.test";
        jdbc.update("INSERT INTO identity_users(id,email,password_hash,status,email_verified_at) VALUES (?,?,?,'ACTIVE',now())",UUID.randomUUID(),email,new BCryptPasswordEncoder(12).encode("Strong-Test-123!"));
        return email;
    }
    String call(String path,Map<String,String> body,int expected)throws Exception{
        return mvc.perform(post("/api/v1/auth/"+path).contentType("application/json").content(json.writeValueAsString(body))).andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
    }
    String request(String email)throws Exception{
        clearInvocations(mail);
        call("password-reset/request",Map.of("email",email),202);
        var msg=ArgumentCaptor.forClass(SimpleMailMessage.class);verify(mail).send(msg.capture());
        var m=Pattern.compile("[0-9]{6}").matcher(msg.getValue().getText());assertThat(m.find()).isTrue();return m.group();
    }
    @Test void resetRevokesEverySessionAndGrantCannotReplay()throws Exception{
        String email=create();
        var login=json.readTree(call("login",Map.of("email",email,"password","Strong-Test-123!"),200));
        var other=json.readTree(call("login",Map.of("email",email,"password","Strong-Test-123!"),200));
        String otp=request(email);
        String grant=json.readTree(call("password-reset/verify",Map.of("email",email,"otp",otp),200)).get("actionToken").asText();
        call("password-reset/verify",Map.of("email",email,"otp",otp),400);
        var payload=Map.of("actionToken",grant,"newPassword","New-Strong-456!");
        call("password-reset/confirm",payload,204);
        call("password-reset/confirm",payload,400);
        for(var session:new JsonNode[]{login,other}){
            mvc.perform(get("/api/v1/me").header("Authorization","Bearer "+session.get("accessToken").asText())).andExpect(status().isUnauthorized());
            call("refresh",Map.of("refreshToken",session.get("refreshToken").asText()),401);
        }
        call("login",Map.of("email",email,"password","Strong-Test-123!"),401);
        call("login",Map.of("email",email,"password","New-Strong-456!"),200);
    }
    @Test void unknownEmailGenericAndOtpPurposeIsolation()throws Exception{
        clearInvocations(mail);
        call("password-reset/request",Map.of("email","absent@example.test"),202);
        verifyNoInteractions(mail);
        String email=create(),otp=request(email);
        call("verify-email",Map.of("email",email,"otp",otp,"registrationToken","a".repeat(43)),400);
        String wrong=otp.equals("000000")?"000001":"000000";
        for(int i=0;i<5;i++)call("password-reset/verify",Map.of("email",email,"otp",wrong),400);
        call("password-reset/verify",Map.of("email",email,"otp",otp),400);
    }
    @Test void expiredGrantFails()throws Exception{
        String email=create(),otp=request(email);
        String grant=json.readTree(call("password-reset/verify",Map.of("email",email,"otp",otp),200)).get("actionToken").asText();
        jdbc.update("UPDATE identity_action_grants SET expires_at=now()-interval '1 second' WHERE user_id=(SELECT id FROM identity_users WHERE email=?)",email);
        call("password-reset/confirm",Map.of("actionToken",grant,"newPassword","New-Strong-456!"),400);
    }
}
