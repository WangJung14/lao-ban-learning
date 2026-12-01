package com.laoban;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers
@SpringBootTest(properties={"identity.enabled=true","identity.otp-secret=synthetic-test-key-not-for-production-123","identity.jwt-secret=synthetic-jwt-key-distinct-from-otp-456"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class IdentityMailpitTest {
    @Container static final PostgreSQLContainer<?> db=new PostgreSQLContainer<>("postgres:17-alpine");
    @Container static final GenericContainer<?> smtp=new GenericContainer<>(DockerImageName.parse("ghcr.io/axllent/mailpit:v1.33.1"))
        .withExposedPorts(1025,8025).waitingFor(Wait.forHttp("/api/v1/info").forPort(8025));
    @DynamicPropertySource static void config(DynamicPropertyRegistry r){
        r.add("DB_URL",db::getJdbcUrl);r.add("DB_USERNAME",db::getUsername);r.add("DB_PASSWORD",db::getPassword);
        r.add("spring.mail.host",smtp::getHost);r.add("spring.mail.port",()->smtp.getMappedPort(1025));
    }
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Test void smtpDeliveryAndOtpActivationWithoutMock()throws Exception{
        String email=UUID.randomUUID()+"@example.test";
        String registrationToken=json.readTree(mvc.perform(post("/api/v1/auth/register").contentType("application/json")
            .content(json.writeValueAsString(Map.of("email",email,"username","mailpit_user","fullName","Mailpit Demo","password","Strong-Test-123!"))))
            .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString()).get("registrationToken").asText();
        URI uri=URI.create("http://"+smtp.getHost()+":"+smtp.getMappedPort(8025)+"/api/v1/message/latest/raw");
        HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        String raw="";
        for(int i=0;i<30;i++){
            var response=client.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(3)).GET().build(),HttpResponse.BodyHandlers.ofString());
            if(response.statusCode()==200){raw=response.body();break;}
            Thread.sleep(200);
        }
        assertThat(raw.contains(email)).as("message delivered to synthetic recipient").isTrue();
        var m=Pattern.compile("Ma OTP: ([0-9]{6})").matcher(raw);
        assertThat(m.find()).as("six-digit OTP in email").isTrue();
        mvc.perform(post("/api/v1/auth/verify-email").contentType("application/json")
            .content(json.writeValueAsString(Map.of("email",email,"otp",m.group(1),"registrationToken",registrationToken))))
            .andExpect(status().isNoContent());
    }
}
