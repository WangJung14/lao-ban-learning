package com.laoban;

import java.util.UUID;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers
@SpringBootTest(properties={"identity.enabled=true","identity.otp-secret=synthetic-test-key-not-for-production-123","identity.jwt-secret=synthetic-jwt-key-distinct-from-otp-456"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class IdentityLoginTest {
    @Container static final PostgreSQLContainer<?> db=new PostgreSQLContainer<>("postgres:17-alpine");
    @DynamicPropertySource static void config(DynamicPropertyRegistry r){
        r.add("DB_URL",db::getJdbcUrl);r.add("DB_USERNAME",db::getUsername);r.add("DB_PASSWORD",db::getPassword);
    }
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    String create(String status){
        String email=UUID.randomUUID()+"@example.test";
        jdbc.update("INSERT INTO identity_users(id,email,password_hash,status,email_verified_at) VALUES (?,?,?,?,now())",UUID.randomUUID(),email,new BCryptPasswordEncoder(12).encode("Strong-Test-123!"),status);
        return email;
    }
    String login(String email,String password,int status)throws Exception{
        return mvc.perform(post("/api/v1/auth/login").contentType("application/json").content(json.writeValueAsString(java.util.Map.of("email",email,"password",password))))
          .andExpect(status().is(status)).andReturn().getResponse().getContentAsString();
    }
    @Test void loginMeLogoutAndRevocation()throws Exception{
        String email=create("ACTIVE");
        String token=json.readTree(login(email,"Strong-Test-123!",200)).get("accessToken").asText();
        mvc.perform(get("/api/v1/me").header("Authorization","Bearer "+token)).andExpect(status().isOk()).andExpect(jsonPath("$.email").value(email)).andExpect(jsonPath("$.role").value("USER"));
        mvc.perform(get("/api/v1/admin/words").header("Authorization","Bearer "+token)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/auth/logout").header("Authorization","Bearer "+token)).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/me").header("Authorization","Bearer "+token)).andExpect(status().isUnauthorized());
    }
    @Test void invalidPasswordAndInactiveAccount()throws Exception{
        login(create("ACTIVE"),"Wrong-password-123!",401);
        login(create("SUSPENDED"),"Strong-Test-123!",401);
        login("absent@example.test","Strong-Test-123!",401);
        mvc.perform(get("/api/v1/me")).andExpect(status().isUnauthorized());
    }
    @Test void softDeletedAndExpiredSessionsAreRejected()throws Exception{
        String email=create("ACTIVE");
        String token=json.readTree(login(email,"Strong-Test-123!",200)).get("accessToken").asText();
        jdbc.update("UPDATE identity_sessions SET access_expires_at=now()-interval '1 second' WHERE user_id=(SELECT id FROM identity_users WHERE email=?)",email);
        mvc.perform(get("/api/v1/me").header("Authorization","Bearer "+token)).andExpect(status().isUnauthorized());
        token=json.readTree(login(email,"Strong-Test-123!",200)).get("accessToken").asText();
        jdbc.update("UPDATE identity_users SET status='DELETED',deleted_at=now() WHERE email=?",email);
        mvc.perform(get("/api/v1/me").header("Authorization","Bearer "+token)).andExpect(status().isUnauthorized());
        login(email,"Strong-Test-123!",401);
    }
}
