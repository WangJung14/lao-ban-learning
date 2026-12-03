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
    @Test void roleBoundaryAndRoleChangeInvalidateAccess()throws Exception{
        String learner=create("ACTIVE"),admin=create("ACTIVE");
        jdbc.update("UPDATE identity_users SET role='ADMIN' WHERE email=?",admin);
        String userToken=json.readTree(login(learner,"Strong-Test-123!",200)).get("accessToken").asText();
        String adminToken=json.readTree(login(admin,"Strong-Test-123!",200)).get("accessToken").asText();
        mvc.perform(get("/api/v1/admin/status")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/status").header("Authorization","Bearer "+userToken)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/status").header("Authorization","Bearer "+adminToken)).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("ADMIN"));
        mvc.perform(get("/api/v1/admin/words").header("Authorization","Bearer "+adminToken)).andExpect(status().isBadRequest());
        jdbc.update("UPDATE identity_users SET role='USER' WHERE email=?",admin);
        mvc.perform(get("/api/v1/admin/status").header("Authorization","Bearer "+adminToken)).andExpect(status().isUnauthorized());
    }
    @Test void invalidPasswordAndInactiveAccount()throws Exception{
        login(create("ACTIVE"),"Wrong-password-123!",401);
        login(create("SUSPENDED"),"Strong-Test-123!",401);
        login("absent@example.test","Strong-Test-123!",401);
        mvc.perform(get("/api/v1/me")).andExpect(status().isUnauthorized());
    }
    String refresh(String raw,int expected)throws Exception{
        return mvc.perform(post("/api/v1/auth/refresh").contentType("application/json")
            .content(json.writeValueAsString(java.util.Map.of("refreshToken",raw))))
            .andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
    }
    @Test void refreshRotationAndReplayRevokeFamily()throws Exception{
        String email=create("ACTIVE");
        var first=json.readTree(login(email,"Strong-Test-123!",200));
        String raw=first.get("refreshToken").asText();
        var second=json.readTree(refresh(raw,200));
        org.assertj.core.api.Assertions.assertThat(second.get("refreshToken").asText()).isNotEqualTo(raw);
        mvc.perform(get("/api/v1/me").header("Authorization","Bearer "+first.get("accessToken").asText())).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/me").header("Authorization","Bearer "+second.get("accessToken").asText())).andExpect(status().isOk());
        refresh(raw,401);
        mvc.perform(get("/api/v1/me").header("Authorization","Bearer "+second.get("accessToken").asText())).andExpect(status().isUnauthorized());
        refresh(second.get("refreshToken").asText(),401);
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject("SELECT count(*) FROM identity_refresh_tokens WHERE token_hash=?",Long.class,raw)).isZero();
    }
    @Test void simultaneousRefreshCanIssueOnlyOnePairAndReplayRevokesIt()throws Exception{
        String email=create("ACTIVE");
        String raw=json.readTree(login(email,"Strong-Test-123!",200)).get("refreshToken").asText();
        try(var executor=java.util.concurrent.Executors.newFixedThreadPool(2)){
            var start=new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.Callable<org.springframework.test.web.servlet.MvcResult> work=()->{
                start.await();
                return mvc.perform(post("/api/v1/auth/refresh").contentType("application/json")
                    .content(json.writeValueAsString(java.util.Map.of("refreshToken",raw)))).andReturn();
            };
            var f1=executor.submit(work);var f2=executor.submit(work);start.countDown();
            var a=f1.get(30,java.util.concurrent.TimeUnit.SECONDS);
            var b=f2.get(30,java.util.concurrent.TimeUnit.SECONDS);
            org.assertj.core.api.Assertions.assertThat(java.util.List.of(a.getResponse().getStatus(),b.getResponse().getStatus())).containsExactlyInAnyOrder(200,401);
            var winner=a.getResponse().getStatus()==200?a:b;
            String access=json.readTree(winner.getResponse().getContentAsString()).get("accessToken").asText();
            mvc.perform(get("/api/v1/me").header("Authorization","Bearer "+access)).andExpect(status().isUnauthorized());
        }
    }
    @Test void expiredRefreshRejected()throws Exception{
        String email=create("ACTIVE");
        var first=json.readTree(login(email,"Strong-Test-123!",200));
        jdbc.update("UPDATE identity_sessions SET refresh_expires_at=now()-interval '1 second' WHERE user_id=(SELECT id FROM identity_users WHERE email=?)",email);
        refresh(first.get("refreshToken").asText(),401);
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
