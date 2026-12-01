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
class IdentityAccountDeletionTest {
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
    String authenticated(String path,Map<String,String> body,String access,int expected)throws Exception{
        return mvc.perform(post("/api/v1/auth/"+path).header("Authorization","Bearer "+access).contentType("application/json").content(json.writeValueAsString(body))).andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
    }
    String access(String email)throws Exception{return json.readTree(call("login",Map.of("email",email,"password","Strong-Test-123!"),200)).get("accessToken").asText();}
    @Test void softDeleteRetainsRecordAndRevokesSessions()throws Exception{
        String email=create(),one=access(email),two=access(email),other=access(create());
        UUID id=jdbc.queryForObject("SELECT id FROM identity_users WHERE email=?",UUID.class,email);
        call("account-deletion/request",Map.of("currentPassword","Strong-Test-123!"),401);
        clearInvocations(mail);
        authenticated("account-deletion/request",Map.of("currentPassword","wrong-password"),one,400);
        verifyNoInteractions(mail);
        authenticated("account-deletion/request",Map.of("currentPassword","Strong-Test-123!"),one,202);
        var msg=ArgumentCaptor.forClass(SimpleMailMessage.class);verify(mail).send(msg.capture());
        var m=Pattern.compile("[0-9]{6}").matcher(msg.getValue().getText());assertThat(m.find()).isTrue();
        String otp=m.group();
        authenticated("account-deletion/verify",Map.of("otp",otp),two,400);
        String grant=json.readTree(authenticated("account-deletion/verify",Map.of("otp",otp),one,200)).get("actionToken").asText();
        var body=Map.of("actionToken",grant);
        authenticated("account-deletion/confirm",body,two,400);
        authenticated("account-deletion/confirm",body,other,400);
        assertThat(jdbc.queryForObject("SELECT status FROM identity_users WHERE id=?",String.class,id)).isEqualTo("ACTIVE");
        authenticated("account-deletion/confirm",body,one,204);
        assertThat(jdbc.queryForObject("SELECT status FROM identity_users WHERE id=?",String.class,id)).isEqualTo("DELETED");
        assertThat(jdbc.queryForObject("SELECT deleted_at IS NOT NULL AND password_hash IS NULL FROM identity_users WHERE id=?",Boolean.class,id)).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM identity_users WHERE email=?",Long.class,email)).isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM identity_sessions WHERE user_id=? AND revoked_at IS NULL",Long.class,id)).isZero();
        mvc.perform(get("/api/v1/me").header("Authorization","Bearer "+one)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/me").header("Authorization","Bearer "+two)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/me").header("Authorization","Bearer "+other)).andExpect(status().isOk());
        call("login",Map.of("email",email,"password","Strong-Test-123!"),401);
        clearInvocations(mail);
        call("password-reset/request",Map.of("email",email),202);
        call("register",Map.of("email",email,"username","deleted_demo","fullName","Deleted Demo","password","Strong-Test-123!"),202);
        verifyNoInteractions(mail);
    }
}
