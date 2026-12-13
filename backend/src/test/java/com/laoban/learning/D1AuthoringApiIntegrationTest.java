package com.laoban.learning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.laoban.identity.application.port.out.AccessTokenIssuer;
import com.laoban.identity.domain.Role;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.time.Instant;
import java.util.UUID;

@Testcontainers
@SpringBootTest(properties={
        "identity.enabled=true",
        "identity.otp-secret=synthetic-test-key-not-for-production-123",
        "identity.jwt-secret=synthetic-jwt-key-distinct-from-otp-456",
        "learning.authoring.d1.enabled=true"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class D1AuthoringApiIntegrationTest {
    @Container
    static final PostgreSQLContainer<?> DB=new PostgreSQLContainer<>("postgres:17-alpine");
    @DynamicPropertySource
    static void config(DynamicPropertyRegistry registry){
        registry.add("DB_URL",DB::getJdbcUrl);
        registry.add("DB_USERNAME",DB::getUsername);
        registry.add("DB_PASSWORD",DB::getPassword);
    }
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource source;
    @Autowired ObjectMapper json;
    @Autowired AccessTokenIssuer tokens;

    @Test
    void signedAdminCanAuthorExactRevisionsButNotPublish()throws Exception{
        var tx=new TransactionTemplate(new DataSourceTransactionManager(source));
        var fixture=tx.execute(s->LearningAuthoringDraftPostgresIntegrationTest.seed(jdbc));
        var actor=fixture.actor();
        Instant now=Instant.now();
        String bearer="Bearer "+tokens.issue(actor.userId(),Role.ADMIN,actor.sessionId(),
                actor.accessTokenId(),now,now.plusSeconds(600));
        String createPath="/api/v2/admin/learning/levels/"+fixture.pin().levelId()+"/drafts";
        ObjectNode create=json.createObjectNode();
        create.putNull("expectedActiveReleaseId");create.putNull("baseReleaseId");
        create.put("versionCode","d1-fixture");create.put("reason","Synthetic authoring");
        create.put("requestId",UUID.randomUUID().toString());
        var dependency=create.putObject("dependency");
        dependency.put("levelId",fixture.pin().levelId().toString());
        dependency.put("releaseId",fixture.pin().releaseId().toString());
        dependency.put("contentDigest",fixture.pin().contentDigest());

        mvc.perform(post(createPath).contentType("application/json").content(create.toString()))
                .andExpect(status().isUnauthorized());
        var response=mvc.perform(post(createPath).header("Authorization",bearer)
                        .contentType("application/json").content(create.toString()))
                .andExpect(status().isCreated()).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.rowVersion").value(1)).andReturn().getResponse();
        String draft=json.readTree(response.getContentAsString()).path("draftId").asText();
        String draftPath="/api/v2/admin/learning/drafts/"+draft;
        mvc.perform(post(createPath).header("Authorization",bearer).contentType("application/json")
                        .content(create.toString())).andExpect(status().isCreated())
                .andExpect(jsonPath("$.draftId").value(draft));

        UUID target=UUID.randomUUID();
        ObjectNode request=json.createObjectNode();
        request.put("expectedDraftVersion",1);request.put("requestId",UUID.randomUUID().toString());
        ObjectNode command=request.putArray("commands").addObject();
        command.put("collection","targets");command.put("op","APPEND");
        ObjectNode value=command.putObject("value");
        value.putObject("ref").put("id",target.toString()).put("revision",1);
        value.putObject("word").put("id",fixture.wordA().toString()).put("revision",1);
        value.put("targetCode","primary");value.put("primaryGlossVi","bạn");value.put("usageBoundary","Synthetic");
        String applyPath=draftPath+"/definitions:apply";
        mvc.perform(post(applyPath).header("Authorization",bearer).contentType("application/json")
                        .content(request.toString())).andExpect(status().isOk())
                .andExpect(jsonPath("$.rowVersion").value(2));
        mvc.perform(post(applyPath).header("Authorization",bearer).contentType("application/json")
                        .content(request.toString())).andExpect(status().isOk())
                .andExpect(jsonPath("$.rowVersion").value(2));
        mvc.perform(get(draftPath+"/definitions").header("Authorization",bearer)
                        .param("collection","targets").param("expectedDraftVersion","2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].value.ref.id").value(target.toString()))
                .andExpect(jsonPath("$.items[0].reviewSubjects[0].state").value("PENDING"));
        mvc.perform(get(draftPath+"/definitions").header("Authorization",bearer)
                        .param("collection","targets").param("expectedDraftVersion","1"))
                .andExpect(status().isConflict());

        // Same request ID, changed payload must conflict; no new item history.
        value.put("primaryGlossVi","changed");
        mvc.perform(post(applyPath).header("Authorization",bearer).contentType("application/json")
                        .content(request.toString())).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM learning_d1_author_items WHERE draft_id=?",
                Long.class,UUID.fromString(draft))).isEqualTo(1L);

        // A valid update followed by a failing command rolls back the full batch.
        request.put("requestId",UUID.randomUUID().toString());request.put("expectedDraftVersion",2);
        command.put("op","UPDATE");command.putObject("expected").put("id",target.toString()).put("revision",1);
        ((ObjectNode)value.get("ref")).put("revision",2);
        ObjectNode invalid=((ObjectNode)command.deepCopy());
        invalid.put("op","REMOVE");invalid.remove("value");
        invalid.putObject("expected").put("id",UUID.randomUUID().toString()).put("revision",1);
        ((com.fasterxml.jackson.databind.node.ArrayNode)request.get("commands")).add(invalid);
        mvc.perform(post(applyPath).header("Authorization",bearer).contentType("application/json")
                        .content(request.toString())).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT row_version FROM learning_authoring_drafts WHERE id=?",
                Long.class,UUID.fromString(draft))).isEqualTo(2L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM learning_d1_author_items WHERE draft_id=?",
                Long.class,UUID.fromString(draft))).isEqualTo(1L);

        // No D1 publication route is enabled by this feature flag.
        mvc.perform(post(draftPath+"/publish").header("Authorization",bearer)
                .contentType("application/json").content("{}")).andExpect(status().isForbidden());
        jdbc.update("UPDATE identity_sessions SET revoked_at=now() WHERE id=?",actor.sessionId());
        mvc.perform(get(draftPath).header("Authorization",bearer)).andExpect(status().isUnauthorized());
    }
}
