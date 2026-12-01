package com.laoban;

import java.util.UUID;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
    String email(){return UUID.randomUUID()+"@example.test";}
    String start(String email)throws Exception{
        clearInvocations(mail);
        mvc.perform(post("/api/v1/auth/register").contentType("application/json").content("{\"email\":\""+email+"\"}")).andExpect(status().isAccepted());
        ArgumentCaptor<SimpleMailMessage> message=ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail).send(message.capture());
        var match=Pattern.compile("[0-9]{6}").matcher(message.getValue().getText());
        assertThat(match.find()).isTrue();return match.group();
    }
    void activate(String email,String otp,int status)throws Exception{
        mvc.perform(post("/api/v1/auth/verify-email").contentType("application/json")
            .content("{\"email\":\""+email+"\",\"otp\":\""+otp+"\",\"password\":\"Strong-Test-123!\"}")).andExpect(status().is(status));
    }
    @Test void registrationActivationAndReplay()throws Exception{
        String email=email(),otp=start(email);
        assertThat(jdbc.queryForObject("SELECT status FROM identity_users WHERE email=?",String.class,email)).isEqualTo("PENDING_VERIFICATION");
        assertThat(jdbc.queryForObject("SELECT otp_hash FROM identity_otp_challenges WHERE user_id=(SELECT id FROM identity_users WHERE email=?)",String.class,email)).hasSize(64).isNotEqualTo(otp);
        activate(email,otp,204);
        assertThat(jdbc.queryForObject("SELECT status FROM identity_users WHERE email=?",String.class,email)).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("SELECT password_hash FROM identity_users WHERE email=?",String.class,email)).startsWith("$2");
        activate(email,otp,400);
    }
    @Test void resendCooldownAndWrongAttemptsPersist()throws Exception{
        String email=email(),otp=start(email);
        clearInvocations(mail);
        mvc.perform(post("/api/v1/auth/verify-email/resend").contentType("application/json").content("{\"email\":\""+email+"\"}")).andExpect(status().isAccepted());
        verifyNoInteractions(mail);
        String wrong=otp.equals("000000")?"000001":"000000";
        for(int i=0;i<5;i++)activate(email,wrong,400);
        activate(email,otp,400);
        assertThat(jdbc.queryForObject("SELECT failed_attempts FROM identity_otp_challenges WHERE user_id=(SELECT id FROM identity_users WHERE email=?)",Integer.class,email)).isEqualTo(5);
    }
    @Test void expiredOtpAndInvalidEmail()throws Exception{
        String email=email(),otp=start(email);
        jdbc.update("UPDATE identity_otp_challenges SET expires_at=now()-interval '1 second' WHERE user_id=(SELECT id FROM identity_users WHERE email=?)",email);
        activate(email,otp,400);
        mvc.perform(post("/api/v1/auth/register").contentType("application/json").content("{\"email\":\"invalid\"}")).andExpect(status().isBadRequest());
    }
    @Test void passwordByteLimit(){
        assertThat(IdentityPolicy.validPassword("a".repeat(72))).isTrue();
        assertThat(IdentityPolicy.validPassword("中".repeat(25))).isFalse();
        assertThat(IdentityPolicy.validPassword("too-short")).isFalse();
    }
}
