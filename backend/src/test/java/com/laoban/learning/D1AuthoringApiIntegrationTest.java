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
import com.laoban.learning.application.port.in.D1MediaIntegrityService;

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

import java.time.Instant;
import java.util.UUID;

import javax.sql.DataSource;

@Testcontainers
@SpringBootTest(
        properties = {
            "identity.enabled=true",
            "identity.otp-secret=synthetic-test-key-not-for-production-123",
            "identity.jwt-secret=synthetic-jwt-key-distinct-from-otp-456",
            "learning.authoring.d1.enabled=true"
        })
@AutoConfigureMockMvc
@ActiveProfiles("test")
class D1AuthoringApiIntegrationTest {
    @Container
    static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void config(DynamicPropertyRegistry registry) {
        registry.add("DB_URL", DB::getJdbcUrl);
        registry.add("DB_USERNAME", DB::getUsername);
        registry.add("DB_PASSWORD", DB::getPassword);
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource source;
    @Autowired ObjectMapper json;
    @Autowired AccessTokenIssuer tokens;
    @Autowired D1MediaIntegrityService mediaIntegrity;

    @Test
    void signedAdminCanAuthorExactRevisionsButNotPublish() throws Exception {
        var tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        var fixture = tx.execute(s -> LearningAuthoringDraftPostgresIntegrationTest.seed(jdbc));
        var actor = fixture.actor();
        Instant now = Instant.now();
        String bearer =
                "Bearer "
                        + tokens.issue(
                                actor.userId(),
                                Role.ADMIN,
                                actor.sessionId(),
                                actor.accessTokenId(),
                                now,
                                now.plusSeconds(600));
        String createPath = "/api/v2/admin/learning/levels/" + fixture.pin().levelId() + "/drafts";
        ObjectNode create = json.createObjectNode();
        create.putNull("expectedActiveReleaseId");
        create.putNull("baseReleaseId");
        create.put("versionCode", "d1-fixture");
        create.put("reason", "Synthetic authoring");
        create.put("requestId", UUID.randomUUID().toString());
        var dependency = create.putObject("dependency");
        dependency.put("levelId", fixture.pin().levelId().toString());
        dependency.put("releaseId", fixture.pin().releaseId().toString());
        dependency.put("contentDigest", fixture.pin().contentDigest());

        mvc.perform(post(createPath).contentType("application/json").content(create.toString()))
                .andExpect(status().isUnauthorized());
        var response =
                mvc.perform(
                                post(createPath)
                                        .header("Authorization", bearer)
                                        .contentType("application/json")
                                        .content(create.toString()))
                        .andExpect(status().isCreated())
                        .andExpect(header().string("Cache-Control", "no-store"))
                        .andExpect(jsonPath("$.rowVersion").value(1))
                        .andReturn()
                        .getResponse();
        String draft = json.readTree(response.getContentAsString()).path("draftId").asText();
        String draftPath = "/api/v2/admin/learning/drafts/" + draft;
        mvc.perform(
                        post(createPath)
                                .header("Authorization", bearer)
                                .contentType("application/json")
                                .content(create.toString()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.draftId").value(draft));

        UUID target = UUID.randomUUID();
        ObjectNode request = json.createObjectNode();
        request.put("expectedDraftVersion", 1);
        request.put("requestId", UUID.randomUUID().toString());
        ObjectNode command = request.putArray("commands").addObject();
        command.put("collection", "targets");
        command.put("op", "APPEND");
        ObjectNode value = command.putObject("value");
        value.putObject("ref").put("id", target.toString()).put("revision", 1);
        value.putObject("word").put("id", fixture.wordA().toString()).put("revision", 1);
        value.put("targetCode", "primary");
        value.put("primaryGlossVi", "bạn");
        value.put("usageBoundary", "Synthetic");
        String applyPath = draftPath + "/definitions:apply";
        mvc.perform(
                        post(applyPath)
                                .header("Authorization", bearer)
                                .contentType("application/json")
                                .content(request.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rowVersion").value(2));
        mvc.perform(
                        post(applyPath)
                                .header("Authorization", bearer)
                                .contentType("application/json")
                                .content(request.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rowVersion").value(2));
        mvc.perform(
                        get(draftPath + "/definitions")
                                .header("Authorization", bearer)
                                .param("collection", "targets")
                                .param("expectedDraftVersion", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].value.ref.id").value(target.toString()))
                .andExpect(jsonPath("$.items[0].reviewSubjects[0].state").value("PENDING"));
        mvc.perform(
                        get(draftPath + "/definitions")
                                .header("Authorization", bearer)
                                .param("collection", "targets")
                                .param("expectedDraftVersion", "1"))
                .andExpect(status().isConflict());

        // Same request ID, changed payload must conflict; no new item history.
        value.put("primaryGlossVi", "changed");
        mvc.perform(
                        post(applyPath)
                                .header("Authorization", bearer)
                                .contentType("application/json")
                                .content(request.toString()))
                .andExpect(status().isConflict());
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM learning_d1_author_items WHERE draft_id=?",
                                Long.class,
                                UUID.fromString(draft)))
                .isEqualTo(1L);

        // A valid update followed by a failing command rolls back the full batch.
        request.put("requestId", UUID.randomUUID().toString());
        request.put("expectedDraftVersion", 2);
        command.put("op", "UPDATE");
        command.putObject("expected").put("id", target.toString()).put("revision", 1);
        ((ObjectNode) value.get("ref")).put("revision", 2);
        ObjectNode invalid = ((ObjectNode) command.deepCopy());
        invalid.put("op", "REMOVE");
        invalid.remove("value");
        invalid.putObject("expected").put("id", UUID.randomUUID().toString()).put("revision", 1);
        ((com.fasterxml.jackson.databind.node.ArrayNode) request.get("commands")).add(invalid);
        mvc.perform(
                        post(applyPath)
                                .header("Authorization", bearer)
                                .contentType("application/json")
                                .content(request.toString()))
                .andExpect(status().isConflict());
        assertThat(
                        jdbc.queryForObject(
                                "SELECT row_version FROM learning_authoring_drafts WHERE id=?",
                                Long.class,
                                UUID.fromString(draft)))
                .isEqualTo(2L);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM learning_d1_author_items WHERE draft_id=?",
                                Long.class,
                                UUID.fromString(draft)))
                .isEqualTo(1L);

        // Server-derived incomplete context and invalid report; no report or rights digest.
        ObjectNode validate = json.createObjectNode();
        validate.put("expectedDraftVersion", 2)
                .putNull("expectedActiveReleaseId")
                .put("requestId", UUID.randomUUID().toString());
        var invalidReport =
                mvc.perform(
                                post(draftPath + "/validate")
                                        .header("Authorization", bearer)
                                        .contentType("application/json")
                                        .content(validate.toString()))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.valid").value(false))
                        .andExpect(jsonPath("$.validationReportDigest").isEmpty())
                        .andExpect(jsonPath("$.rightsDigest").isEmpty())
                        .andReturn()
                        .getResponse();
        var report = json.readTree(invalidReport.getContentAsString());
        assertThat(report.path("issues").toString())
                .contains("TARGET_MISSING", "DEFAULT_AUDIO_MISSING", "REVIEW_PENDING");
        String context = report.path("contextDigest").asText();
        assertThat(context).hasSize(64);
        var replayReport =
                mvc.perform(
                                post(draftPath + "/validate")
                                        .header("Authorization", bearer)
                                        .contentType("application/json")
                                        .content(validate.toString()))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse();
        assertThat(json.readTree(replayReport.getContentAsString())).isEqualTo(report);

        // No assets or offline text clearance in this fixture: real diagnostic fails closed.
        var media = mediaIntegrity.check(actor, UUID.fromString(draft), 2);
        assertThat(media.mediaChecksPass()).isFalse();
        assertThat(media.distributionAuthorized()).isFalse();
        assertThat(media.snapshot().catalogRightsDigest()).isNull();
        assertThat(media.issues())
                .anyMatch(issue -> issue.code().equals("CATALOG_OFFLINE_POLICY_UNAVAILABLE"));
        assertThat(media.issues()).anyMatch(issue -> issue.code().equals("DEFAULT_AUDIO_MISSING"));

        UUID reviewer = UUID.randomUUID(),
                reviewerSession = UUID.randomUUID(),
                reviewerToken = UUID.randomUUID();
        jdbc.update(
                """
INSERT INTO identity_users(id,email,username,full_name,password_hash,role,status,email_verified_at)
VALUES (?,'d1-reviewer@example.test','d1_reviewer','Synthetic reviewer','synthetic-hash',
    'ADMIN','ACTIVE',now())
""",
                reviewer);
        jdbc.update(
                """
INSERT INTO identity_sessions(id,user_id,access_token_id,created_at,access_expires_at,refresh_expires_at)
VALUES (?,?,?,now(),now()+interval '1 hour',now()+interval '1 day')
""",
                reviewerSession,
                reviewer,
                reviewerToken);
        jdbc.update(
                "INSERT INTO learning_candidate_duties(actor_id,duty) VALUES"
                        + " (?,'EDITORIAL'),(?,'EDITORIAL')",
                reviewer,
                actor.userId());
        String reviewBearer =
                "Bearer "
                        + tokens.issue(
                                reviewer,
                                Role.ADMIN,
                                reviewerSession,
                                reviewerToken,
                                now,
                                now.plusSeconds(600));
        var page =
                mvc.perform(
                                get(draftPath + "/definitions")
                                        .header("Authorization", bearer)
                                        .param("collection", "targets")
                                        .param("expectedDraftVersion", "2"))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse();
        var subject =
                json.readTree(page.getContentAsString())
                        .path("items")
                        .get(0)
                        .path("reviewSubjects")
                        .get(0);
        ObjectNode review = json.createObjectNode();
        review.put("requestId", UUID.randomUUID().toString()).put("expectedDraftVersion", 2);
        review.set("dependency", dependency);
        review.put("contextDigest", context);
        review.set("item", subject.path("item"));
        review.put("bodyDigest", subject.path("bodyDigest").asText());
        review.put("result", "APPROVED").put("evidenceRef", "Synthetic editorial check");
        mvc.perform(
                        post(draftPath + "/reviews")
                                .header("Authorization", bearer)
                                .contentType("application/json")
                                .content(review.toString()))
                .andExpect(status().isForbidden());
        var approval =
                mvc.perform(
                                post(draftPath + "/reviews")
                                        .header("Authorization", reviewBearer)
                                        .contentType("application/json")
                                        .content(review.toString()))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.result").value("APPROVED"))
                        .andReturn()
                        .getResponse();
        String approvalId = json.readTree(approval.getContentAsString()).path("reviewId").asText();
        mvc.perform(
                        post(draftPath + "/reviews")
                                .header("Authorization", reviewBearer)
                                .contentType("application/json")
                                .content(review.toString()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reviewId").value(approvalId));
        mvc.perform(
                        get(draftPath + "/definitions")
                                .header("Authorization", bearer)
                                .param("collection", "targets")
                                .param("expectedDraftVersion", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].reviewSubjects[0].state").value("APPROVED"));
        jdbc.update(
                "DELETE FROM learning_candidate_duties WHERE actor_id=? AND duty='EDITORIAL'",
                reviewer);
        mvc.perform(
                        get(draftPath + "/definitions")
                                .header("Authorization", bearer)
                                .param("collection", "targets")
                                .param("expectedDraftVersion", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].reviewSubjects[0].state").value("STALE"));
        jdbc.update(
                "INSERT INTO learning_candidate_duties(actor_id,duty) VALUES (?,'EDITORIAL')",
                reviewer);

        // Actual draft rights decisions for synthetic content, never a distribution grant.
        validate.put("requestId", UUID.randomUUID().toString());
        var reviewedResponse =
                mvc.perform(
                                post(draftPath + "/validate")
                                        .header("Authorization", bearer)
                                        .contentType("application/json")
                                        .content(validate.toString()))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.valid").value(false))
                        .andReturn()
                        .getResponse();
        var reviewedReport = json.readTree(reviewedResponse.getContentAsString());
        assertThat(reviewedReport.path("reviewSetDigest").asText()).hasSize(64);
        UUID rightsActor = UUID.randomUUID(),
                rightsSession = UUID.randomUUID(),
                rightsToken = UUID.randomUUID();
        jdbc.update(
                """
INSERT INTO identity_users(id,email,username,full_name,password_hash,role,status,email_verified_at)
VALUES (?,'d1-rights@example.test','d1_rights','Synthetic rights reviewer','synthetic-hash',
    'ADMIN','ACTIVE',now())
""",
                rightsActor);
        jdbc.update(
                """
INSERT INTO identity_sessions(id,user_id,access_token_id,created_at,access_expires_at,refresh_expires_at)
VALUES (?,?,?,now(),now()+interval '1 hour',now()+interval '1 day')
""",
                rightsSession,
                rightsActor,
                rightsToken);
        jdbc.update(
                "INSERT INTO learning_candidate_duties(actor_id,duty) VALUES"
                        + " (?,'RIGHTS'),(?,'RIGHTS')",
                rightsActor,
                reviewer);
        String rightsBearer =
                "Bearer "
                        + tokens.issue(
                                rightsActor,
                                Role.ADMIN,
                                rightsSession,
                                rightsToken,
                                now,
                                now.plusSeconds(600));
        ObjectNode rights = json.createObjectNode();
        rights.put("requestId", UUID.randomUUID().toString())
                .put("expectedDraftVersion", 2)
                .put("contentDigest", reviewedReport.path("contentDigest").asText())
                .putNull("expectedDecisionId")
                .put("status", "CLEARED")
                .put("offlineAllowed", true)
                .put("evidenceRef", "Synthetic content rights fixture only");
        String rightsPath = draftPath + "/rights";
        mvc.perform(
                        post(rightsPath)
                                .header("Authorization", reviewBearer)
                                .contentType("application/json")
                                .content(rights.toString()))
                .andExpect(status().isForbidden());
        var rightsResponse =
                mvc.perform(
                                post(rightsPath)
                                        .header("Authorization", rightsBearer)
                                        .contentType("application/json")
                                        .content(rights.toString()))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.status").value("CLEARED"))
                        .andReturn()
                        .getResponse();
        String decisionId =
                json.readTree(rightsResponse.getContentAsString()).path("decisionId").asText();
        mvc.perform(
                        post(rightsPath)
                                .header("Authorization", rightsBearer)
                                .contentType("application/json")
                                .content(rights.toString()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.decisionId").value(decisionId));
        rights.put("requestId", UUID.randomUUID().toString())
                .put("status", "RESTRICTED")
                .put("offlineAllowed", false);
        mvc.perform(
                        post(rightsPath)
                                .header("Authorization", rightsBearer)
                                .contentType("application/json")
                                .content(rights.toString()))
                .andExpect(status().isConflict());
        rights.put("expectedDecisionId", decisionId);
        mvc.perform(
                        post(rightsPath)
                                .header("Authorization", rightsBearer)
                                .contentType("application/json")
                                .content(rights.toString()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("RESTRICTED"))
                .andExpect(jsonPath("$.offlineAllowed").value(false));
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM learning_d1_draft_rights WHERE draft_id=?",
                                Long.class,
                                UUID.fromString(draft)))
                .isEqualTo(2L);
        validate.put("requestId", UUID.randomUUID().toString());
        var restrictedResponse =
                mvc.perform(
                                post(draftPath + "/validate")
                                        .header("Authorization", bearer)
                                        .contentType("application/json")
                                        .content(validate.toString()))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.valid").value(false))
                        .andExpect(jsonPath("$.rightsDigest").isEmpty())
                        .andReturn()
                        .getResponse();
        assertThat(restrictedResponse.getContentAsString()).contains("LEARNING_RIGHTS_RESTRICTED");

        // Update same item to new exact revision; prior review cannot carry over.
        ((com.fasterxml.jackson.databind.node.ArrayNode) request.get("commands")).remove(1);
        request.put("requestId", UUID.randomUUID().toString());
        mvc.perform(
                        post(applyPath)
                                .header("Authorization", bearer)
                                .contentType("application/json")
                                .content(request.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rowVersion").value(3));
        mvc.perform(
                        get(draftPath + "/definitions")
                                .header("Authorization", bearer)
                                .param("collection", "targets")
                                .param("expectedDraftVersion", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].value.ref.revision").value(2))
                .andExpect(jsonPath("$.items[0].reviewSubjects[0].state").value("PENDING"));
        review.put("requestId", UUID.randomUUID().toString());
        mvc.perform(
                        post(draftPath + "/reviews")
                                .header("Authorization", reviewBearer)
                                .contentType("application/json")
                                .content(review.toString()))
                .andExpect(status().isConflict());

        // No D1 publication route is enabled by this feature flag.
        mvc.perform(
                        post(draftPath + "/publish")
                                .header("Authorization", bearer)
                                .contentType("application/json")
                                .content("{}"))
                .andExpect(status().isForbidden());
        jdbc.update("UPDATE identity_sessions SET revoked_at=now() WHERE id=?", actor.sessionId());
        mvc.perform(get(draftPath).header("Authorization", bearer))
                .andExpect(status().isUnauthorized());
    }
}
