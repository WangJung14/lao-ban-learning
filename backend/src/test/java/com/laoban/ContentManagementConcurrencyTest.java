package com.laoban;

import com.fasterxml.jackson.databind.JsonNode;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@SpringBootTest(properties={"identity.enabled=true","identity.otp-secret=synthetic-test-key-not-for-production-123","identity.jwt-secret=synthetic-jwt-key-distinct-from-otp-456"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ContentManagementConcurrencyTest {
    @Container static final PostgreSQLContainer<?> db=new PostgreSQLContainer<>("postgres:17-alpine");
    @DynamicPropertySource static void config(DynamicPropertyRegistry r){
        r.add("DB_URL",db::getJdbcUrl);r.add("DB_USERNAME",db::getUsername);r.add("DB_PASSWORD",db::getPassword);
    }
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;

    record Actor(UUID id,String token){}

    Actor actor()throws Exception{
        UUID id=UUID.randomUUID();String email=id+"@example.test";
        jdbc.update("INSERT INTO identity_users(id,email,password_hash,status,email_verified_at,role) VALUES (?,?,?,'ACTIVE',now(),'ADMIN')",
            id,email,new BCryptPasswordEncoder(12).encode("Strong-Test-123!"));
        String result=mvc.perform(post("/api/v1/auth/login").contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email",email,"password","Strong-Test-123!"))))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return new Actor(id,json.readTree(result).get("accessToken").asText());
    }

    JsonNode postAdmin(Actor actor,String path,Object body,int expected)throws Exception{
        String response=mvc.perform(post("/api/v1/admin/"+path).header("Authorization","Bearer "+actor.token())
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
            .andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
        return response.isBlank()?null:json.readTree(response);
    }

    JsonNode newLevel(Actor actor)throws Exception{
        var curriculum=postAdmin(actor,"curriculums",Map.of("code","T_"+UUID.randomUUID().toString().substring(0,8),
            "name","Synthetic "+UUID.randomUUID(),"version","1","description","Demo"),201);
        return postAdmin(actor,"levels",Map.of("curriculumId",curriculum.get("id").asText(),"code","HSK1",
            "name","HSK 1","sortOrder",1),201);
    }

    @Test
    void concurrentCurriculumUpdatesRejectStaleVersionAndWriteOneAudit()throws Exception{
        var firstAdmin=actor();var secondAdmin=actor();
        var created=postAdmin(firstAdmin,"curriculums",Map.of("code","T_"+UUID.randomUUID().toString().substring(0,8),
            "name","Synthetic "+UUID.randomUUID(),"version","1","description","Demo"),201);
        UUID id=UUID.fromString(created.get("id").asText());
        var firstBody=Map.of("code",created.get("code").asText(),"name",created.get("name").asText(),"version",created.get("version").asText(),"description","Concurrent A","rowVersion",1);
        var secondBody=Map.of("code",created.get("code").asText(),"name",created.get("name").asText(),"version",created.get("version").asText(),"description","Concurrent B","rowVersion",1);
        var statuses=runTogether(
            patch("/api/v1/admin/curriculums/"+id).header("Authorization","Bearer "+firstAdmin.token()).contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(json.writeValueAsString(firstBody)),
            patch("/api/v1/admin/curriculums/"+id).header("Authorization","Bearer "+secondAdmin.token()).contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(json.writeValueAsString(secondBody)));
        assertThat(statuses).containsExactlyInAnyOrder(200,409);
        assertThat(jdbc.queryForObject("SELECT row_version FROM curriculums WHERE id=?",Long.class,id)).isEqualTo(2L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM content_audit_logs WHERE entity_id=? AND action='CURRICULUM_UPDATED'",Integer.class,id)).isEqualTo(1);
        String audited=jdbc.queryForObject("SELECT after_data->>'description' FROM content_audit_logs WHERE entity_id=? AND action='CURRICULUM_UPDATED'",String.class,id);
        assertThat(audited).isIn("Concurrent A","Concurrent B");
        assertThat(jdbc.queryForObject("SELECT description FROM curriculums WHERE id=?",String.class,id)).isEqualTo(audited);
    }

    @Test
    void concurrentTopicUpdatesRejectStaleVersionAndWriteOneAudit()throws Exception{
        var firstAdmin=actor();var secondAdmin=actor();var level=newLevel(firstAdmin);
        UUID draft=UUID.fromString(level.get("draftId").asText());UUID levelId=UUID.fromString(level.get("id").asText());
        var topic=postAdmin(firstAdmin,"topics",Map.of("levelId",levelId,"draftId",draft,"code","RACE","name","Race topic","sortOrder",1),201);
        UUID topicId=UUID.fromString(topic.get("id").asText());
        var firstBody=Map.of("draftId",draft,"rowVersion",1,"code","RACE_A","name","Race A","sortOrder",1);
        var secondBody=Map.of("draftId",draft,"rowVersion",1,"code","RACE_B","name","Race B","sortOrder",1);
        var statuses=runTogether(
            patch("/api/v1/admin/topics/"+topicId).header("Authorization","Bearer "+firstAdmin.token()).contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(json.writeValueAsString(firstBody)),
            patch("/api/v1/admin/topics/"+topicId).header("Authorization","Bearer "+secondAdmin.token()).contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(json.writeValueAsString(secondBody)));
        assertThat(statuses).containsExactlyInAnyOrder(200,409);
        assertThat(jdbc.queryForObject("SELECT row_version FROM content_topic_drafts WHERE release_id=? AND topic_id=?",Long.class,draft,topicId)).isEqualTo(2L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM content_audit_logs WHERE entity_id=? AND action='TOPIC_UPDATED'",Integer.class,topicId)).isEqualTo(1);
        String audited=jdbc.queryForObject("SELECT after_data->>'name' FROM content_audit_logs WHERE entity_id=? AND action='TOPIC_UPDATED'",String.class,topicId);
        assertThat(audited).isIn("Race A","Race B");
        assertThat(jdbc.queryForObject("SELECT name FROM content_topic_drafts WHERE release_id=? AND topic_id=?",String.class,draft,topicId)).isEqualTo(audited);
    }

    @Test
    void concurrentVocabularyUpdatesRejectStaleRevisionAndWriteOneAudit()throws Exception{
        var firstAdmin=actor();var secondAdmin=actor();String draft=newLevel(firstAdmin).get("draftId").asText();
        var created=postAdmin(firstAdmin,"words",Map.of("draftId",draft,"hanzi","学习","pinyin","xué xí","meaningVi","Học tập",
            "partOfSpeech",List.of("VERB"),"examples",List.of(Map.of("hanzi","我学习汉语。","pinyin","wǒ xuéxí hànyǔ","meaningVi","Tôi học tiếng Trung"))),201);
        UUID wordId=UUID.fromString(created.get("id").asText());
        var firstBody=Map.of("draftId",draft,"expectedRevisionNo",1,"hanzi","学习","pinyin","xué xí","meaningVi","Concurrent A",
            "partOfSpeech",List.of("VERB"),"examples",List.of(Map.of("hanzi","我学习汉语。","pinyin","wǒ xuéxí hànyǔ","meaningVi","Tôi học tiếng Trung")));
        var secondBody=Map.of("draftId",draft,"expectedRevisionNo",1,"hanzi","学习","pinyin","xué xí","meaningVi","Concurrent B",
            "partOfSpeech",List.of("VERB"),"examples",List.of(Map.of("hanzi","我学习汉语。","pinyin","wǒ xuéxí hànyǔ","meaningVi","Tôi học tiếng Trung")));
        var statuses=runTogether(
            patch("/api/v1/admin/words/"+wordId).header("Authorization","Bearer "+firstAdmin.token()).contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(json.writeValueAsString(firstBody)),
            patch("/api/v1/admin/words/"+wordId).header("Authorization","Bearer "+secondAdmin.token()).contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(json.writeValueAsString(secondBody)));
        assertThat(statuses).containsExactlyInAnyOrder(200,409);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM word_revisions WHERE word_id=?",Integer.class,wordId)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT revision_no FROM release_words WHERE release_id=? AND word_id=?",Integer.class,UUID.fromString(draft),wordId)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM content_audit_logs WHERE entity_id=? AND action='WORD_UPDATED'",Integer.class,wordId)).isEqualTo(1);
        String audited=jdbc.queryForObject("SELECT after_data->>'meaningVi' FROM content_audit_logs WHERE entity_id=? AND action='WORD_UPDATED'",String.class,wordId);
        assertThat(audited).isIn("Concurrent A","Concurrent B");
        assertThat(jdbc.queryForObject("SELECT meaning_vi FROM word_revisions WHERE word_id=? AND revision_no=2",String.class,wordId)).isEqualTo(audited);
    }

    private List<Integer> runTogether(MockHttpServletRequestBuilder first,MockHttpServletRequestBuilder second)throws Exception{
        var start=new CountDownLatch(1);
        try(var executor=Executors.newFixedThreadPool(2)){
            Future<Integer> one=executor.submit(()->{start.await();return mvc.perform(first).andReturn().getResponse().getStatus();});
            Future<Integer> two=executor.submit(()->{start.await();return mvc.perform(second).andReturn().getResponse().getStatus();});
            start.countDown();
            return List.of(one.get(30,TimeUnit.SECONDS),two.get(30,TimeUnit.SECONDS));
        }
    }
}
