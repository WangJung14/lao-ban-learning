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
class IdentityPasswordChangeTest {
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
    @Test void changeRequiresPasswordAndOtpBoundToSession()throws Exception{
        String email=create(),one=access(email),two=access(email),other=access(create());
        call("password-change/request",Map.of("currentPassword","Strong-Test-123!"),401);
        clearInvocations(mail);
        authenticated("password-change/request",Map.of("currentPassword","incorrect-password"),one,400);
        verifyNoInteractions(mail);
        authenticated("password-change/request",Map.of("currentPassword","Strong-Test-123!"),one,202);
        var msg=ArgumentCaptor.forClass(SimpleMailMessage.class);verify(mail).send(msg.capture());
        var m=Pattern.compile("[0-9]{6}").matcher(msg.getValue().getText());assertThat(m.find()).isTrue();String otp=m.group();
        authenticated("password-change/verify",Map.of("otp",otp),two,400);
        authenticated("password-change/verify",Map.of("otp",otp),other,400);
        String grant=json.readTree(authenticated("password-change/verify",Map.of("otp",otp),one,200)).get("actionToken").asText();
        var body=Map.of("actionToken",grant,"newPassword","Changed-Strong-456!");
        call("password-reset/confirm",body,400);
        authenticated("password-change/confirm",body,two,400);
        authenticated("password-change/confirm",body,one,204);
        authenticated("password-change/confirm",body,one,401);
        mvc.perform(get("/api/v1/me").header("Authorization","Bearer "+two)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/me").header("Authorization","Bearer "+other)).andExpect(status().isOk());
        call("login",Map.of("email",email,"password","Strong-Test-123!"),401);
        call("login",Map.of("email",email,"password","Changed-Strong-456!"),200);
    }
}
