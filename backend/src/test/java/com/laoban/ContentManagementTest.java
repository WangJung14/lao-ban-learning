package com.laoban;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.*;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.*;

@Testcontainers
@SpringBootTest(
        properties = {
            "identity.enabled=true",
            "identity.otp-secret=synthetic-test-key-not-for-production-123",
            "identity.jwt-secret=synthetic-jwt-key-distinct-from-otp-456"
        })
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ContentManagementTest {
    @Container
    static final PostgreSQLContainer<?> db = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void config(DynamicPropertyRegistry r) {
        r.add("DB_URL", db::getJdbcUrl);
        r.add("DB_USERNAME", db::getUsername);
        r.add("DB_PASSWORD", db::getPassword);
    }

    @Autowired MockMvc mvc;
    @MockitoSpyBean JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired com.laoban.ingestion.application.port.in.ImportWorker worker;

    record Actor(UUID id, String token) {}

    Actor actor(String role) throws Exception {
        UUID id = UUID.randomUUID();
        String email = id + "@example.test";
        jdbc.update(
                "INSERT INTO identity_users(id,email,password_hash,status,email_verified_at,role)"
                        + " VALUES (?,?,?,'ACTIVE',now(),?)",
                id,
                email,
                new BCryptPasswordEncoder(12).encode("Strong-Test-123!"),
                role);
        String result =
                mvc.perform(
                                post("/api/v1/auth/login")
                                        .contentType("application/json")
                                        .content(
                                                json.writeValueAsString(
                                                        Map.of(
                                                                "email",
                                                                email,
                                                                "password",
                                                                "Strong-Test-123!"))))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return new Actor(id, json.readTree(result).get("accessToken").asText());
    }

    JsonNode postAdmin(Actor a, String path, Object body, int expected) throws Exception {
        String response =
                mvc.perform(
                                post("/api/v1/admin/" + path)
                                        .header("Authorization", "Bearer " + a.token())
                                        .contentType("application/json")
                                        .content(json.writeValueAsString(body)))
                        .andExpect(status().is(expected))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return response.isBlank() ? null : json.readTree(response);
    }

    Map<String, Object> curriculum() {
        return Map.of(
                "code",
                "T_" + UUID.randomUUID().toString().substring(0, 8),
                "name",
                "Synthetic " + UUID.randomUUID(),
                "version",
                "1",
                "description",
                "Demo");
    }

    @Test
    void curriculumAuthorizationAndAudit() throws Exception {
        var admin = actor("ADMIN");
        var user = actor("USER");
        var body = curriculum();
        mvc.perform(get("/api/v1/admin/curriculums")).andExpect(status().isUnauthorized());
        postAdmin(user, "curriculums", body, 403);
        var result = postAdmin(admin, "curriculums", body, 201);
        String id = result.get("id").asText();
        postAdmin(admin, "curriculums", body, 409);
        var patch = new HashMap<>(body);
        patch.put("rowVersion", 1);
        patch.put("description", "Changed");
        mvc.perform(
                        patch("/api/v1/admin/curriculums/" + id)
                                .header("Authorization", "Bearer " + admin.token())
                                .contentType("application/json")
                                .content(json.writeValueAsString(patch)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rowVersion").value(2));
        mvc.perform(
                        patch("/api/v1/admin/curriculums/" + id)
                                .header("Authorization", "Bearer " + admin.token())
                                .contentType("application/json")
                                .content(json.writeValueAsString(patch)))
                .andExpect(status().isConflict());
        postAdmin(admin, "curriculums/" + id + "/archive", Map.of("rowVersion", 2), 204);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM content_audit_logs WHERE entity_id=? AND"
                                        + " actor_id=?",
                                Long.class,
                                UUID.fromString(id),
                                admin.id()))
                .isEqualTo(3L);
    }

    @Test
    void publishedCurriculumCannotBeChanged() throws Exception {
        var admin = actor("ADMIN");
        var body = new HashMap<>(curriculum());
        body.put("rowVersion", 1);
        mvc.perform(
                        patch("/api/v1/admin/curriculums/00000000-0000-4000-8000-000000000001")
                                .header("Authorization", "Bearer " + admin.token())
                                .contentType("application/json")
                                .content(json.writeValueAsString(body)))
                .andExpect(status().isConflict());
    }

    @Test
    void newLevelCreatesDraftAndPublishedMetadataIsIsolated() throws Exception {
        var admin = actor("ADMIN");
        var curriculum = postAdmin(admin, "curriculums", curriculum(), 201);
        var body =
                Map.of(
                        "curriculumId",
                        curriculum.get("id").asText(),
                        "code",
                        "HSK1",
                        "name",
                        "HSK 1",
                        "description",
                        "Demo",
                        "sortOrder",
                        1,
                        "targetVocabularyCount",
                        504);
        var level = postAdmin(admin, "levels", body, 201);
        String id = level.get("id").asText();
        assertThat(level.get("actualVocabularyCount").asInt()).isZero();
        mvc.perform(get("/api/v1/levels/" + id)).andExpect(status().isNotFound());
        postAdmin(admin, "levels", body, 409);
        String legacy = "00000000-0000-4000-8000-000000000002";
        UUID legacyId = UUID.fromString(legacy);
        long releasesBefore =
                jdbc.queryForObject(
                        "SELECT count(*) FROM catalog_releases WHERE level_id=?",
                        Long.class,
                        legacyId);
        long draftsBefore =
                jdbc.queryForObject(
                        "SELECT count(*) FROM content_level_drafts WHERE level_id=?",
                        Long.class,
                        legacyId);
        postAdmin(admin, "levels/" + legacy + "/drafts", Map.of("version", "managed-test"), 409);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM catalog_releases WHERE level_id=?",
                                Long.class,
                                legacyId))
                .isEqualTo(releasesBefore);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM content_level_drafts WHERE level_id=?",
                                Long.class,
                                legacyId))
                .isEqualTo(draftsBefore);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM content_audit_logs WHERE entity_id=? AND"
                                        + " action='LEVEL_DRAFT_CREATED'",
                                Long.class,
                                legacyId))
                .isZero();
        mvc.perform(get("/api/v1/levels/" + legacy))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("HSK 1 · Demo"));
        UUID wordId = UUID.fromString("00000000-0000-4000-8000-000000000108");
        mvc.perform(get("/api/v1/words/" + wordId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meaningVi").value("Học tập"));
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "UPDATE word_revisions SET meaning_vi='tampered' WHERE"
                                                + " word_id=? AND revision_no=1",
                                        wordId))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
    }

    JsonNode newLevel(Actor admin) throws Exception {
        var cur = postAdmin(admin, "curriculums", curriculum(), 201);
        return postAdmin(
                admin,
                "levels",
                Map.of(
                        "curriculumId",
                        cur.get("id").asText(),
                        "code",
                        "HSK1",
                        "name",
                        "HSK 1",
                        "sortOrder",
                        1),
                201);
    }

    @Test
    void topicScopeVersionAndArchive() throws Exception {
        var admin = actor("ADMIN");
        var level = newLevel(admin);
        String draft = level.get("draftId").asText();
        var body =
                Map.of(
                        "levelId",
                        level.get("id").asText(),
                        "draftId",
                        draft,
                        "code",
                        "FAMILY",
                        "name",
                        "Gia đình",
                        "nameZh",
                        "家庭",
                        "sortOrder",
                        1);
        var topic = postAdmin(admin, "topics", body, 201);
        String id = topic.get("id").asText();
        postAdmin(admin, "topics", body, 409);
        var wrong = new HashMap<>(body);
        wrong.put("levelId", UUID.randomUUID().toString());
        postAdmin(admin, "topics", wrong, 409);
        postAdmin(
                admin, "topics/" + id + "/archive", Map.of("draftId", draft, "rowVersion", 1), 204);
        postAdmin(
                admin, "topics/" + id + "/archive", Map.of("draftId", draft, "rowVersion", 1), 409);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT archived FROM content_topic_drafts WHERE topic_id=?",
                                Boolean.class,
                                UUID.fromString(id)))
                .isTrue();
    }

    Map<String, Object> word(String draft) {
        return Map.of(
                "draftId",
                draft,
                "hanzi",
                "学习",
                "pinyin",
                "xué xí",
                "meaningVi",
                "Học tập",
                "traditional",
                "學習",
                "partOfSpeech",
                List.of("VERB"),
                "examples",
                List.of(
                        Map.of(
                                "hanzi",
                                "我学习汉语。",
                                "pinyin",
                                "wǒ xuéxí hànyǔ",
                                "meaningVi",
                                "Tôi học tiếng Trung")));
    }

    @Test
    void vocabularyIsRevisionedAndDraftOnly() throws Exception {
        var admin = actor("ADMIN");
        var level = newLevel(admin);
        String draft = level.get("draftId").asText();
        var body = new HashMap<>(word(draft));
        var created = postAdmin(admin, "words", body, 201);
        String id = created.get("id").asText();
        postAdmin(admin, "words", body, 409);
        var wrong = new HashMap<>(body);
        wrong.put("topicIds", List.of(UUID.randomUUID().toString()));
        postAdmin(admin, "words", wrong, 409);
        body.put("expectedRevisionNo", 1);
        body.put("meaningVi", "Học tập, học hỏi");
        mvc.perform(
                        patch("/api/v1/admin/words/" + id)
                                .header("Authorization", "Bearer " + admin.token())
                                .contentType("application/json")
                                .content(json.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revisionNo").value(2));
        mvc.perform(
                        patch("/api/v1/admin/words/" + id)
                                .header("Authorization", "Bearer " + admin.token())
                                .contentType("application/json")
                                .content(json.writeValueAsString(body)))
                .andExpect(status().isConflict());
        mvc.perform(get("/api/v1/words/" + id)).andExpect(status().isNotFound());
        postAdmin(
                admin,
                "words/" + id + "/remove-from-draft",
                Map.of("draftId", draft, "expectedRevisionNo", 2),
                204);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM word_revisions WHERE word_id=?",
                                Long.class,
                                UUID.fromString(id)))
                .isEqualTo(2L);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM release_words WHERE word_id=?",
                                Long.class,
                                UUID.fromString(id)))
                .isZero();
    }

    @Test
    void vocabularyListAndRevisionHistoryBatchLoadRelatedRows() throws Exception {
        var admin = actor("ADMIN");
        String draft = newLevel(admin).get("draftId").asText();
        var levelId =
                jdbc.queryForObject(
                        "SELECT level_id FROM content_level_drafts WHERE release_id=?",
                        UUID.class,
                        UUID.fromString(draft));
        var topic =
                postAdmin(
                        admin,
                        "topics",
                        Map.of(
                                "levelId",
                                levelId,
                                "draftId",
                                draft,
                                "code",
                                "BATCH",
                                "name",
                                "Batch topic",
                                "sortOrder",
                                1),
                        201);
        var hanziCharacter =
                postAdmin(
                        admin,
                        "characters",
                        Map.of(
                                "hanzi",
                                "学",
                                "readings",
                                List.of(Map.of("pinyin", "xué", "meaningVi", "Học")),
                                "strokeCount",
                                8,
                                "meaningVi",
                                "Học"),
                        201);
        var xiCharacter =
                postAdmin(
                        admin,
                        "characters",
                        Map.of(
                                "hanzi",
                                "习",
                                "readings",
                                List.of(Map.of("pinyin", "xí", "meaningVi", "Tập")),
                                "strokeCount",
                                3,
                                "meaningVi",
                                "Tập"),
                        201);
        var firstBody = new HashMap<>(word(draft));
        firstBody.put("topicIds", List.of(topic.get("id").asText()));
        var first = postAdmin(admin, "words", firstBody, 201);
        var links =
                Map.of(
                        "draftId",
                        draft,
                        "expectedRevisionNo",
                        1,
                        "characters",
                        List.of(
                                Map.of(
                                        "characterId",
                                        hanziCharacter.get("id").asText(),
                                        "position",
                                        0,
                                        "reading",
                                        "xué"),
                                Map.of(
                                        "characterId",
                                        xiCharacter.get("id").asText(),
                                        "position",
                                        1,
                                        "reading",
                                        "xí")));
        mvc.perform(
                        put("/api/v1/admin/words/" + first.get("id").asText() + "/characters")
                                .header("Authorization", "Bearer " + admin.token())
                                .contentType("application/json")
                                .content(json.writeValueAsString(links)))
                .andExpect(status().isOk());
        var secondWord = new HashMap<>(word(draft));
        secondWord.put("hanzi", "学习者");
        secondWord.put("pinyin", "xué xí zhě");
        secondWord.put("meaningVi", "Người học");
        secondWord.put("topicIds", List.of(topic.get("id").asText()));
        var second = postAdmin(admin, "words", secondWord, 201);

        clearInvocations(jdbc);
        var listResult =
                json.readTree(
                        mvc.perform(
                                        get("/api/v1/admin/words")
                                                .param("draftId", draft)
                                                .param("size", "20")
                                                .header("Authorization", "Bearer " + admin.token()))
                                .andExpect(status().isOk())
                                .andReturn()
                                .getResponse()
                                .getContentAsString());
        assertThat(listResult.get("items").size()).isEqualTo(2);
        assertThat(listResult.get("page").asInt()).isZero();
        assertThat(listResult.get("size").asInt()).isEqualTo(20);
        assertThat(listResult.get("totalElements").asLong()).isEqualTo(2);
        assertThat(listResult.get("items").get(0).get("id").asText())
                .isLessThan(listResult.get("items").get(1).get("id").asText());
        var itemsByHanzi = new HashMap<String, JsonNode>();
        listResult.get("items").forEach(item -> itemsByHanzi.put(item.get("hanzi").asText(), item));
        var firstItem = itemsByHanzi.get("学习");
        assertThat(firstItem.get("examples").get(0).get("hanzi").asText()).isEqualTo("我学习汉语。");
        assertThat(firstItem.get("examples").get(0).get("pinyin").asText())
                .isEqualTo("wǒ xuéxí hànyǔ");
        assertThat(firstItem.get("examples").get(0).get("meaningVi").asText())
                .isEqualTo("Tôi học tiếng Trung");
        assertThat(firstItem.get("topicIds").get(0).asText()).isEqualTo(topic.get("id").asText());
        assertThat(firstItem.get("characters").size()).isEqualTo(2);
        assertThat(firstItem.get("characters").get(0).get("position").asInt()).isZero();
        assertThat(firstItem.get("characters").get(0).get("characterId").asText())
                .isEqualTo(hanziCharacter.get("id").asText());
        assertThat(firstItem.get("characters").get(1).get("position").asInt()).isEqualTo(1);
        assertThat(firstItem.get("characters").get(1).get("characterId").asText())
                .isEqualTo(xiCharacter.get("id").asText());
        var secondItem = itemsByHanzi.get("学习者");
        assertThat(secondItem.get("examples").get(0).get("meaningVi").asText())
                .isEqualTo("Tôi học tiếng Trung");
        assertThat(secondItem.get("topicIds").get(0).asText()).isEqualTo(topic.get("id").asText());
        assertThat(secondItem.get("characters")).isEmpty();
        verify(jdbc, times(1))
                .query(
                        contains("FROM word_revision_examples"),
                        any(RowMapper.class),
                        any(Object[].class));
        verify(jdbc, times(1))
                .query(
                        contains("FROM release_word_topics"),
                        any(RowMapper.class),
                        any(Object[].class));
        verify(jdbc, times(1))
                .query(
                        contains("FROM word_character_links"),
                        any(RowMapper.class),
                        any(Object[].class));

        clearInvocations(jdbc);
        var firstPage =
                json.readTree(
                        mvc.perform(
                                        get("/api/v1/admin/words")
                                                .param("draftId", draft)
                                                .param("page", "0")
                                                .param("size", "1")
                                                .header("Authorization", "Bearer " + admin.token()))
                                .andExpect(status().isOk())
                                .andReturn()
                                .getResponse()
                                .getContentAsString());
        var secondPage =
                json.readTree(
                        mvc.perform(
                                        get("/api/v1/admin/words")
                                                .param("draftId", draft)
                                                .param("page", "1")
                                                .param("size", "1")
                                                .header("Authorization", "Bearer " + admin.token()))
                                .andExpect(status().isOk())
                                .andReturn()
                                .getResponse()
                                .getContentAsString());
        assertThat(firstPage.get("items").get(0).get("id").asText())
                .isEqualTo(listResult.get("items").get(0).get("id").asText());
        assertThat(secondPage.get("items").get(0).get("id").asText())
                .isEqualTo(listResult.get("items").get(1).get("id").asText());
        assertThat(firstPage.get("totalElements").asLong()).isEqualTo(2);
        assertThat(secondPage.get("totalPages").asInt()).isEqualTo(2);

        String wordId = first.get("id").asText();
        var update = new HashMap<>(word(draft));
        update.put("meaningVi", "Học hỏi");
        update.put("topicIds", List.of(topic.get("id").asText()));
        update.put("expectedRevisionNo", 2);
        mvc.perform(
                        patch("/api/v1/admin/words/" + wordId)
                                .header("Authorization", "Bearer " + admin.token())
                                .contentType("application/json")
                                .content(json.writeValueAsString(update)))
                .andExpect(status().isOk());
        clearInvocations(jdbc);
        var history =
                json.readTree(
                        mvc.perform(
                                        get("/api/v1/admin/words/" + wordId + "/revisions")
                                                .param("draftId", draft)
                                                .header("Authorization", "Bearer " + admin.token()))
                                .andExpect(status().isOk())
                                .andReturn()
                                .getResponse()
                                .getContentAsString());
        assertThat(history.get("items").size()).isEqualTo(3);
        assertThat(history.get("items").get(0).get("revision").get("revisionNo").asInt())
                .isEqualTo(3);
        assertThat(
                        history.get("items")
                                .get(0)
                                .get("revision")
                                .get("content")
                                .get("meaningVi")
                                .asText())
                .isEqualTo("Học hỏi");
        assertThat(
                        history.get("items")
                                .get(0)
                                .get("revision")
                                .get("content")
                                .get("examples")
                                .get(0)
                                .get("meaningVi")
                                .asText())
                .isEqualTo("Tôi học tiếng Trung");
        assertThat(history.get("items").get(0).get("characters").size()).isEqualTo(2);
        assertThat(history.get("items").get(0).get("currentDraft").asBoolean()).isTrue();
        assertThat(history.get("items").get(1).get("revision").get("revisionNo").asInt())
                .isEqualTo(2);
        assertThat(history.get("items").get(1).get("characters").size()).isEqualTo(2);
        assertThat(history.get("items").get(2).get("revision").get("revisionNo").asInt())
                .isEqualTo(1);
        assertThat(history.get("items").get(2).get("characters")).isEmpty();
        verify(jdbc, times(1))
                .query(
                        contains("FROM word_revision_examples"),
                        any(RowMapper.class),
                        any(Object[].class));
        verify(jdbc, times(1))
                .query(
                        contains("FROM word_character_links"),
                        any(RowMapper.class),
                        any(Object[].class));
        verify(jdbc, times(1))
                .query(
                        contains("FROM release_words w JOIN catalog_releases r"),
                        any(RowMapper.class),
                        any(Object[].class));
    }

    @Test
    void characterLinksPinRevisionAndRepeatedPositions() throws Exception {
        var admin = actor("ADMIN");
        var level = newLevel(admin);
        String draft = level.get("draftId").asText();
        var body =
                Map.of(
                        "hanzi",
                        "妈",
                        "traditional",
                        "媽",
                        "readings",
                        List.of(Map.of("pinyin", "mā", "meaningVi", "Mẹ")),
                        "strokeCount",
                        6,
                        "meaningVi",
                        "Mẹ");
        var character = postAdmin(admin, "characters", body, 201);
        String cid = character.get("id").asText();
        postAdmin(admin, "characters", body, 409);
        var word =
                postAdmin(
                        admin,
                        "words",
                        Map.of(
                                "draftId",
                                draft,
                                "hanzi",
                                "妈妈",
                                "pinyin",
                                "māma",
                                "meaningVi",
                                "Mẹ"),
                        201);
        String wid = word.get("id").asText();
        var links =
                Map.of(
                        "draftId",
                        draft,
                        "expectedRevisionNo",
                        1,
                        "characters",
                        List.of(
                                Map.of("characterId", cid, "position", 0, "reading", "mā"),
                                Map.of("characterId", cid, "position", 1, "reading", "mā")));
        mvc.perform(
                        put("/api/v1/admin/words/" + wid + "/characters")
                                .header("Authorization", "Bearer " + admin.token())
                                .contentType("application/json")
                                .content(json.writeValueAsString(links)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revisionNo").value(2))
                .andExpect(jsonPath("$.characters.length()").value(2));
        var replay =
                Map.of(
                        "draftId",
                        draft,
                        "expectedRevisionNo",
                        2,
                        "characters",
                        List.of(
                                Map.of(
                                        "characterId",
                                        cid,
                                        "position",
                                        1,
                                        "reading",
                                        "MĀ",
                                        "expectedCharacterRevisionNo",
                                        1),
                                Map.of(
                                        "characterId",
                                        cid,
                                        "position",
                                        0,
                                        "reading",
                                        "mā",
                                        "expectedCharacterRevisionNo",
                                        1)));
        mvc.perform(
                        put("/api/v1/admin/words/" + wid + "/characters")
                                .header("Authorization", "Bearer " + admin.token())
                                .contentType("application/json")
                                .content(json.writeValueAsString(replay)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revisionNo").value(2));
        var update = new HashMap<>(body);
        update.remove("hanzi");
        update.put("expectedRevisionNo", 1);
        update.put("meaningVi", "Mẹ, má");
        mvc.perform(
                        patch("/api/v1/admin/characters/" + cid)
                                .header("Authorization", "Bearer " + admin.token())
                                .contentType("application/json")
                                .content(json.writeValueAsString(update)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revisionNo").value(2));
        mvc.perform(
                        put("/api/v1/admin/words/" + wid + "/characters")
                                .header("Authorization", "Bearer " + admin.token())
                                .contentType("application/json")
                                .content(json.writeValueAsString(replay)))
                .andExpect(status().isConflict());
        mvc.perform(
                        get("/api/v1/admin/words/" + wid)
                                .param("draftId", draft)
                                .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.characters[0].characterRevisionNo").value(1));
    }

    @Test
    void restoreCreatesNewRevisionAndCompareShowsChangedFields() throws Exception {
        var admin = actor("ADMIN");
        String draft = newLevel(admin).get("draftId").asText();
        var body = new HashMap<>(word(draft));
        var created = postAdmin(admin, "words", body, 201);
        String id = created.get("id").asText();
        body.put("expectedRevisionNo", 1);
        body.put("meaningVi", "Học hỏi");
        mvc.perform(
                        patch("/api/v1/admin/words/" + id)
                                .header("Authorization", "Bearer " + admin.token())
                                .contentType("application/json")
                                .content(json.writeValueAsString(body)))
                .andExpect(status().isOk());
        mvc.perform(
                        get("/api/v1/admin/words/" + id + "/compare")
                                .param("from", "1")
                                .param("to", "2")
                                .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changes.meaningVi.after").value("Học hỏi"));
        var restored =
                postAdmin(
                        admin,
                        "words/" + id + "/restore",
                        Map.of(
                                "draftId",
                                draft,
                                "revisionNo",
                                1,
                                "expectedRevisionNo",
                                2,
                                "reason",
                                "Restore synthetic example"),
                        200);
        assertThat(restored.get("revisionNo").asInt()).isEqualTo(3);
        assertThat(restored.get("meaningVi").asText()).isEqualTo("Học tập");
        mvc.perform(
                        get("/api/v1/admin/words/" + id + "/revisions")
                                .param("draftId", draft)
                                .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.items[0].currentDraft").value(true));
        postAdmin(
                admin,
                "words/" + id + "/restore",
                Map.of(
                        "draftId",
                        draft,
                        "revisionNo",
                        1,
                        "expectedRevisionNo",
                        2,
                        "reason",
                        "Stale"),
                409);
    }

    Map<String, Object> importBody(String draft, List<?> items) {
        return Map.of(
                "schemaVersion",
                "1.0",
                "draftId",
                draft,
                "mode",
                "CREATE_ONLY",
                "source",
                Map.of("name", "synthetic", "licenseReference", "internal-demo"),
                "items",
                items);
    }

    JsonNode submit(Actor admin, UUID key, Object body, int expected) throws Exception {
        var result =
                mvc.perform(
                                post("/api/v1/admin/imports")
                                        .header("Authorization", "Bearer " + admin.token())
                                        .header("Idempotency-Key", key.toString())
                                        .contentType("application/json")
                                        .content(json.writeValueAsString(body)))
                        .andExpect(status().is(expected))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return result.isBlank() ? null : json.readTree(result);
    }

    @Test
    void sourceIdentityMappingIsStableAndAdminOnly() throws Exception {
        var admin = actor("ADMIN");
        var user = actor("USER");
        String draft = newLevel(admin).get("draftId").asText();
        String sourceId = "fixture-" + UUID.randomUUID();
        var row =
                Map.of(
                        "sourceId",
                        sourceId,
                        "hanzi",
                        "学习",
                        "pinyin",
                        "xué xí",
                        "meaning_vi",
                        "Synthetic learning");
        var body = importBody(draft, List.of(row));
        UUID key = UUID.randomUUID();
        String job = submit(admin, key, body, 202).get("id").asText();
        String lookup = "/api/v1/admin/imports/source-mappings";
        String results = "/api/v1/admin/imports/" + job + "/mappings";

        mvc.perform(get(results).header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isConflict());
        assertThat(
                        postAdmin(admin, "imports/" + job + "/validate", Map.of(), 200)
                                .get("status")
                                .asText())
                .isEqualTo("VALIDATED");
        postAdmin(admin, "imports/" + job + "/apply", Map.of(), 202);
        assertThat(worker.runOnce()).isTrue();
        String mapped =
                mvc.perform(get(results).header("Authorization", "Bearer " + admin.token()))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$[0].sourceId").value(sourceId))
                        .andExpect(jsonPath("$[0].revisionNo").value(1))
                        .andExpect(jsonPath("$[0].hanzi").value("学习"))
                        .andExpect(jsonPath("$[0].pinyin").value("xué xí"))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        String wordId = json.readTree(mapped).get(0).get("wordId").asText();
        mvc.perform(
                        get(lookup)
                                .param("sourceName", "synthetic")
                                .param("sourceId", sourceId)
                                .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.wordId").value(wordId));
        mvc.perform(get(lookup).param("sourceName", "synthetic").param("sourceId", sourceId))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(results).header("Authorization", "Bearer " + user.token()))
                .andExpect(status().isForbidden());
        assertThat(submit(admin, key, body, 202).get("id").asText()).isEqualTo(job);

        String anotherDraft = newLevel(admin).get("draftId").asText();
        String another =
                submit(admin, UUID.randomUUID(), importBody(anotherDraft, List.of(row)), 202)
                        .get("id")
                        .asText();
        assertThat(
                        postAdmin(admin, "imports/" + another + "/validate", Map.of(), 200)
                                .get("status")
                                .asText())
                .isEqualTo("VALIDATION_FAILED");
        mvc.perform(
                        get("/api/v1/admin/imports/" + another + "/errors")
                                .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].errors[0].code").value("SOURCE_ID_EXISTS"));
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM word_source_mappings WHERE source_name=? AND"
                                        + " source_id=?",
                                Long.class,
                                "synthetic",
                                sourceId))
                .isEqualTo(1L);
    }

    @Test
    void sourceMappingRollsBackWithFailedImport() throws Exception {
        var admin = actor("ADMIN");
        String draft = newLevel(admin).get("draftId").asText();
        String sourceId = "rollback-" + UUID.randomUUID();
        var first =
                Map.of(
                        "sourceId",
                        sourceId,
                        "hanzi",
                        "学习",
                        "pinyin",
                        "xué xí",
                        "meaning_vi",
                        "Synthetic learning");
        var second =
                Map.of(
                        "sourceId",
                        sourceId + "-2",
                        "hanzi",
                        "谢谢",
                        "pinyin",
                        "xiè xie",
                        "meaning_vi",
                        "Synthetic thanks");
        String job =
                submit(admin, UUID.randomUUID(), importBody(draft, List.of(first, second)), 202)
                        .get("id")
                        .asText();
        postAdmin(admin, "imports/" + job + "/validate", Map.of(), 200);
        postAdmin(admin, "imports/" + job + "/apply", Map.of(), 202);
        jdbc.update(
                "UPDATE content_import_items SET raw_data='{}'::jsonb WHERE job_id=? AND"
                        + " row_number=2",
                UUID.fromString(job));
        assertThat(worker.runOnce()).isTrue();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT status FROM content_import_jobs WHERE id=?",
                                String.class,
                                UUID.fromString(job)))
                .isEqualTo("FAILED");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM word_source_mappings WHERE import_job_id=?",
                                Long.class,
                                UUID.fromString(job)))
                .isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM release_words WHERE release_id=?",
                                Long.class,
                                UUID.fromString(draft)))
                .isZero();
    }

    @Test
    void duplicateAndMalformedSourceIdsFailValidation() throws Exception {
        var admin = actor("ADMIN");
        String draft = newLevel(admin).get("draftId").asText();
        var rows =
                List.of(
                        Map.of(
                                "sourceId",
                                "0001",
                                "hanzi",
                                "学习",
                                "pinyin",
                                "xué xí",
                                "meaning_vi",
                                "A"),
                        Map.of(
                                "sourceId",
                                "0001",
                                "hanzi",
                                "谢谢",
                                "pinyin",
                                "xiè xie",
                                "meaning_vi",
                                "B"),
                        Map.of(
                                "sourceId",
                                "../unsafe",
                                "hanzi",
                                "书",
                                "pinyin",
                                "shū",
                                "meaning_vi",
                                "C"));
        String job =
                submit(admin, UUID.randomUUID(), importBody(draft, rows), 202).get("id").asText();
        var validated = postAdmin(admin, "imports/" + job + "/validate", Map.of(), 200);
        assertThat(validated.get("status").asText()).isEqualTo("VALIDATION_FAILED");
        assertThat(validated.get("invalidItems").asInt()).isEqualTo(2);
        mvc.perform(
                        get("/api/v1/admin/imports/" + job + "/errors")
                                .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].errors[0].code").value("DUPLICATE_SOURCE_ID"))
                .andExpect(jsonPath("$.items[1].errors[0].code").value("INVALID_SOURCE_ID"));
    }

    @Test
    void importStagingIsIdempotentAndDoesNotWriteVocabulary() throws Exception {
        var admin = actor("ADMIN");
        String draft = newLevel(admin).get("draftId").asText();
        UUID key = UUID.randomUUID();
        var body =
                importBody(
                        draft,
                        List.of(
                                Map.of(
                                        "hanzi",
                                        "你好",
                                        "pinyin",
                                        "nǐ hǎo",
                                        "meaning_vi",
                                        "Xin chào")));
        var first = submit(admin, key, body, 202);
        var second = submit(admin, key, body, 202);
        assertThat(first.get("id").asText()).isEqualTo(second.get("id").asText());
        assertThat(first.get("status").asText()).isEqualTo("RECEIVED");
        submit(admin, key, importBody(draft, List.of(Map.of("hanzi", "谢谢"))), 409);
        submit(admin, UUID.randomUUID(), importBody(draft, List.of()), 400);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM release_words WHERE release_id=?",
                                Long.class,
                                UUID.fromString(draft)))
                .isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM content_import_items WHERE job_id=?",
                                Long.class,
                                UUID.fromString(first.get("id").asText())))
                .isEqualTo(1L);
    }

    @Test
    void importValidationReportsRowsAndDoesNotWriteCatalog() throws Exception {
        var admin = actor("ADMIN");
        String draft = newLevel(admin).get("draftId").asText();
        var valid = Map.of("hanzi", "你好", "pinyin", "nǐ hǎo", "meaning_vi", "Xin chào");
        var job =
                submit(
                        admin,
                        UUID.randomUUID(),
                        importBody(
                                draft,
                                List.of(
                                        valid,
                                        valid,
                                        Map.of("hanzi", "谢谢", "meaning_vi", "Cảm ơn"),
                                        Map.of("hanzi", "书", "pinyin", 12, "meaning_vi", "Sách"))),
                        202);
        String id = job.get("id").asText();
        var validation = postAdmin(admin, "imports/" + id + "/validate", Map.of(), 200);
        assertThat(validation.get("status").asText()).isEqualTo("VALIDATION_FAILED");
        assertThat(validation.get("validItems").asInt()).isEqualTo(1);
        assertThat(validation.get("invalidItems").asInt()).isEqualTo(3);
        mvc.perform(
                        get("/api/v1/admin/imports/" + id + "/errors")
                                .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].row").value(2))
                .andExpect(jsonPath("$.items[0].errors[0].code").value("DUPLICATE_IN_BATCH"))
                .andExpect(jsonPath("$.items[1].errors[0].code").value("REQUIRED_FIELD"))
                .andExpect(jsonPath("$.items[2].errors[0].code").value("INVALID_TYPE"));
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM release_words WHERE release_id=?",
                                Long.class,
                                UUID.fromString(draft)))
                .isZero();
        var good = submit(admin, UUID.randomUUID(), importBody(draft, List.of(valid)), 202);
        var ready =
                postAdmin(admin, "imports/" + good.get("id").asText() + "/validate", Map.of(), 200);
        assertThat(ready.get("status").asText()).isEqualTo("VALIDATED");
        assertThat(ready.get("validatedDraftVersion").asLong()).isEqualTo(1L);
    }

    String readyJob(Actor admin, String draft) throws Exception {
        var job =
                submit(
                        admin,
                        UUID.randomUUID(),
                        importBody(
                                draft,
                                List.of(
                                        Map.of(
                                                "hanzi",
                                                "你好",
                                                "pinyin",
                                                "nǐ hǎo",
                                                "meaning_vi",
                                                "Xin chào"),
                                        Map.of(
                                                "hanzi",
                                                "谢谢",
                                                "pinyin",
                                                "xiè xie",
                                                "meaning_vi",
                                                "Cảm ơn"))),
                        202);
        String id = job.get("id").asText();
        postAdmin(admin, "imports/" + id + "/apply", Map.of(), 409);
        assertThat(
                        postAdmin(admin, "imports/" + id + "/validate", Map.of(), 200)
                                .get("status")
                                .asText())
                .isEqualTo("VALIDATED");
        assertThat(
                        postAdmin(admin, "imports/" + id + "/apply", Map.of(), 202)
                                .get("status")
                                .asText())
                .isEqualTo("QUEUED");
        return id;
    }

    @Test
    void importWorkerCommitsExactlyOnceEvenWithConcurrentWorkers() throws Exception {
        var admin = actor("ADMIN");
        String draft = newLevel(admin).get("draftId").asText();
        String id = readyJob(admin, draft);
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var start = new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.Callable<Boolean> task =
                    () -> {
                        start.await();
                        return worker.runOnce();
                    };
            var one = executor.submit(task);
            var two = executor.submit(task);
            start.countDown();
            assertThat(
                            List.of(
                                    one.get(30, java.util.concurrent.TimeUnit.SECONDS),
                                    two.get(30, java.util.concurrent.TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
        }
        mvc.perform(
                        get("/api/v1/admin/imports/" + id)
                                .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.committedItems").value(2));
        postAdmin(admin, "imports/" + id + "/retry", Map.of(), 409);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM release_words WHERE release_id=?",
                                Long.class,
                                UUID.fromString(draft)))
                .isEqualTo(2L);
    }

    @Test
    void failedBatchRollsBackAndCanRetryWithoutDuplicate() throws Exception {
        var admin = actor("ADMIN");
        String draft = newLevel(admin).get("draftId").asText();
        String id = readyJob(admin, draft);
        UUID job = UUID.fromString(id);
        String raw =
                jdbc.queryForObject(
                        "SELECT raw_data::text FROM content_import_items WHERE job_id=? AND"
                                + " row_number=2",
                        String.class,
                        job);
        // Simulate corrupted staging after validation; first insert must also roll back.
        jdbc.update(
                "UPDATE content_import_items SET raw_data='{}'::jsonb WHERE job_id=? AND"
                        + " row_number=2",
                job);
        assertThat(worker.runOnce()).isTrue();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT status FROM content_import_jobs WHERE id=?",
                                String.class,
                                job))
                .isEqualTo("FAILED");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM release_words WHERE release_id=?",
                                Long.class,
                                UUID.fromString(draft)))
                .isZero();
        jdbc.update(
                "UPDATE content_import_items SET raw_data=CAST(? AS jsonb) WHERE job_id=? AND"
                        + " row_number=2",
                raw,
                job);
        postAdmin(admin, "imports/" + id + "/retry", Map.of(), 202);
        assertThat(worker.runOnce()).isTrue();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT committed_items FROM content_import_jobs WHERE id=?",
                                Integer.class,
                                job))
                .isEqualTo(2);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT attempt FROM content_import_jobs WHERE id=?",
                                Integer.class,
                                job))
                .isEqualTo(2);
    }

    @Test
    void staleDraftAndCancelledJobNeverWriteBatch() throws Exception {
        var admin = actor("ADMIN");
        String draft = newLevel(admin).get("draftId").asText();
        String id = readyJob(admin, draft);
        postAdmin(admin, "words", word(draft), 201);
        assertThat(worker.runOnce()).isTrue();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT status FROM content_import_jobs WHERE id=?",
                                String.class,
                                UUID.fromString(id)))
                .isEqualTo("FAILED");
        postAdmin(admin, "imports/" + id + "/retry", Map.of(), 409);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM release_words WHERE release_id=?",
                                Long.class,
                                UUID.fromString(draft)))
                .isEqualTo(1L);
        String another = newLevel(admin).get("draftId").asText();
        String cancelled = readyJob(admin, another);
        postAdmin(admin, "imports/" + cancelled + "/cancel", Map.of(), 200);
        assertThat(worker.runOnce()).isFalse();
    }

    @Test
    void expiredClaimIsRecovered() throws Exception {
        var admin = actor("ADMIN");
        String draft = newLevel(admin).get("draftId").asText();
        String id = readyJob(admin, draft);
        UUID job = UUID.fromString(id);
        jdbc.update(
                "UPDATE content_import_jobs SET"
                        + " status='PROCESSING',claim_id=?,lease_until=now()-interval '1"
                        + " second',attempt=1 WHERE id=?",
                UUID.randomUUID(),
                job);
        assertThat(worker.runOnce()).isTrue();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT status FROM content_import_jobs WHERE id=?",
                                String.class,
                                job))
                .isEqualTo("COMPLETED");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT attempt FROM content_import_jobs WHERE id=?",
                                Integer.class,
                                job))
                .isEqualTo(2);
    }

    @Test
    void auditIsActorBoundFilterableAndAppendOnly() throws Exception {
        var admin = actor("ADMIN");
        var user = actor("USER");
        var created = postAdmin(admin, "curriculums", curriculum(), 201);
        String entity = created.get("id").asText();
        mvc.perform(get("/api/v1/admin/audit-logs")).andExpect(status().isUnauthorized());
        mvc.perform(
                        get("/api/v1/admin/audit-logs")
                                .header("Authorization", "Bearer " + user.token()))
                .andExpect(status().isForbidden());
        var result =
                mvc.perform(
                                get("/api/v1/admin/audit-logs")
                                        .param("entityId", entity)
                                        .param("actorId", admin.id().toString())
                                        .param("action", "CURRICULUM_CREATED")
                                        .header("Authorization", "Bearer " + admin.token()))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.totalElements").value(1))
                        .andExpect(jsonPath("$.items[0].actor.userId").value(admin.id().toString()))
                        .andExpect(jsonPath("$.items[0].actor.role").value("ADMIN"))
                        .andExpect(jsonPath("$.items[0].correlationId").isNotEmpty())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        String id = json.readTree(result).get("items").get(0).get("id").asText();
        mvc.perform(
                        get("/api/v1/admin/audit-logs/" + id)
                                .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.after.id").value(entity));
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "DELETE FROM content_audit_logs WHERE id=?",
                                        UUID.fromString(id)))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        mvc.perform(
                        get("/api/v1/admin/audit-logs/" + id)
                                .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isOk());
    }

    @Test
    void unsupportedRoutesAndInvalidStagingPayloadAreRejected() throws Exception {
        var admin = actor("ADMIN");
        String draft = newLevel(admin).get("draftId").asText();
        postAdmin(admin, "words/" + UUID.randomUUID() + "/publish", Map.of(), 403);
        var body =
                importBody(
                        draft,
                        List.of(
                                Map.of(
                                        "hanzi",
                                        "你好",
                                        "pinyin",
                                        "nǐ hǎo",
                                        "meaning_vi",
                                        "Invalid" + (char) 0 + "text")));
        submit(admin, UUID.randomUUID(), body, 400);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM content_import_jobs WHERE draft_id=?",
                                Long.class,
                                UUID.fromString(draft)))
                .isZero();
    }

    @Test
    void characterLookupRevisionAndDuplicateReadingValidation() throws Exception {
        var admin = actor("ADMIN");
        var user = actor("USER");
        var body =
                Map.of(
                        "hanzi",
                        "𠀀",
                        "readings",
                        List.of(Map.of("pinyin", "hē", "meaningVi", "Synthetic")),
                        "meaningVi",
                        "Synthetic",
                        "strokeCount",
                        2);
        String id = postAdmin(admin, "characters", body, 201).get("id").asText();
        mvc.perform(
                        get("/api/v1/admin/characters/lookup")
                                .param("hanzi", "𠀀", "龘")
                                .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(id));
        mvc.perform(
                        get("/api/v1/admin/characters/lookup")
                                .param("hanzi", "𠀀", "𠀀")
                                .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isBadRequest());
        mvc.perform(
                        get("/api/v1/admin/characters/lookup")
                                .param("hanzi", "𠀀")
                                .header("Authorization", "Bearer " + user.token()))
                .andExpect(status().isForbidden());
        mvc.perform(
                        get("/api/v1/admin/characters/" + id)
                                .param("revisionNo", "1")
                                .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revisionNo").value(1));
        mvc.perform(
                        get("/api/v1/admin/characters/" + id)
                                .param("revisionNo", "2")
                                .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isNotFound());
        postAdmin(
                admin,
                "characters",
                Map.of(
                        "hanzi",
                        "龘",
                        "meaningVi",
                        "Synthetic",
                        "readings",
                        List.of(
                                Map.of("pinyin", "dá", "meaningVi", "A"),
                                Map.of("pinyin", "DÁ", "meaningVi", "B"))),
                400);
    }

    @Test
    void adminReleaseHistoryUsesConstantQueryBudgetAndCurrentDigestRights() throws Exception {
        var admin = actor("ADMIN");
        var user = actor("USER");
        var level = newLevel(admin);
        UUID levelId = UUID.fromString(level.get("id").asText());
        UUID draft = UUID.fromString(level.get("draftId").asText());
        UUID curriculum =
                jdbc.queryForObject(
                        "SELECT curriculum_id FROM levels WHERE id=?", UUID.class, levelId);
        String digest = "a".repeat(64);
        Map<String, UUID> expectedDecisions = new HashMap<>();
        List<String> historical = new ArrayList<>();
        String legacy = null;
        for (int i = 0; i < 99; i++) {
            UUID release = UUID.randomUUID();
            historical.add(release.toString());
            jdbc.update(
                    """
INSERT INTO catalog_releases(id,level_id,version,status) VALUES (?,?,?,'RETIRED')
""",
                    release,
                    levelId,
                    "history-" + i);
            if (i == 0) {
                legacy = release.toString();
                continue;
            }
            jdbc.update(
                    """
INSERT INTO published_level_snapshots(release_id,level_id,curriculum_id,name,description,sort_order)
VALUES (?,?,?,'History','',0)
""",
                    release,
                    levelId,
                    curriculum);
            jdbc.update(
                    """
INSERT INTO catalog_release_seals(release_id,schema_version,content_digest,policy_version,kind,sealed_by,word_count,character_count,link_count)
VALUES (?,1,?,1,'MANAGED',?,0,0,0)
""",
                    release,
                    digest,
                    admin.id());
            jdbc.update(
                    """
INSERT INTO content_level_drafts(release_id,level_id,name,description,sort_order,closed_at)
VALUES (?,?,'History','',0,now())
""",
                    release,
                    levelId);
            appendHistoryDecision(admin, release, digest, "CLEARED", true);
            UUID latest = appendHistoryDecision(admin, release, digest, "RESTRICTED", false);
            expectedDecisions.put(release.toString(), latest);
            // A newer decision for a different digest must not override this seal.
            appendHistoryDecision(admin, release, "b".repeat(64), "CLEARED", true);
        }
        String detailPath = "/api/v1/admin/releases/" + draft;
        JsonNode draftDetail =
                json.readTree(
                        mvc.perform(
                                        get(detailPath)
                                                .header("Authorization", "Bearer " + admin.token()))
                                .andExpect(status().isOk())
                                .andReturn()
                                .getResponse()
                                .getContentAsString());
        String draftDigest = draftDetail.get("contentDigest").asText();
        assertThat(draftDigest).matches("[a-f0-9]{64}");
        UUID draftDecision = appendHistoryDecision(admin, draft, draftDigest, "CLEARED", true);
        String path = "/api/v1/admin/levels/" + levelId + "/releases";
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).header("Authorization", "Bearer " + user.token()))
                .andExpect(status().isForbidden());

        int draftIndex =
                jdbc.queryForObject(
                        "SELECT count(*) FROM catalog_releases WHERE level_id=? AND id<?",
                        Integer.class,
                        levelId,
                        draft);
        int historicIndex = draftIndex == 0 ? 1 : 0;
        JsonNode small = historyPage(admin, path, historicIndex, 1);
        assertThat(small.get("items").size()).isEqualTo(1);
        assertThat(small.get("totalElements").asInt()).isEqualTo(100);
        assertHistoryQueryBudget(false);

        JsonNode draftOnly = historyPage(admin, path, draftIndex, 1);
        assertThat(draftOnly.get("items").get(0).get("id").asText()).isEqualTo(draft.toString());
        assertHistoryQueryBudget(true);

        JsonNode all = historyPage(admin, path, 0, 100);
        assertHistoryQueryBudget(true);
        assertThat(all.get("totalElements").asInt()).isEqualTo(100);
        assertThat(all.get("totalPages").asInt()).isEqualTo(1);
        assertThat(all.get("items").size()).isEqualTo(100);
        List<String> actualOrder = new ArrayList<>();
        for (JsonNode item : all.get("items")) {
            String id = item.get("id").asText();
            actualOrder.add(id);
            if (id.equals(draft.toString())) {
                assertThat(item.get("contentDigest").asText()).isEqualTo(draftDigest);
                assertThat(item.get("textRightsDecisionId").asText())
                        .isEqualTo(draftDecision.toString());
                assertThat(item.get("offlineAllowed").asBoolean()).isTrue();
            } else if (id.equals(legacy)) {
                assertThat(item.get("kind").asText()).isEqualTo("LEGACY");
                assertThat(item.get("textRightsStatus").asText()).isEqualTo("PENDING");
                assertThat(item.get("textRightsDecisionId").isNull()).isTrue();
            } else {
                assertThat(item.get("contentDigest").asText()).isEqualTo(digest);
                assertThat(item.get("textRightsStatus").asText()).isEqualTo("RESTRICTED");
                assertThat(item.get("textRightsDecisionId").asText())
                        .isEqualTo(expectedDecisions.get(id).toString());
                assertThat(item.get("offlineAllowed").asBoolean()).isFalse();
            }
        }
        assertThat(actualOrder).isSorted();
        assertThat(actualOrder).doesNotHaveDuplicates();

        JsonNode empty = historyPage(admin, path, 1, 100);
        assertHistoryQueryBudget(false);
        assertThat(empty.get("items").size()).isZero();
        assertThat(empty.get("totalElements").asInt()).isEqualTo(100);
        assertThat(empty.get("totalPages").asInt()).isEqualTo(1);

        // A changed draft digest must not inherit a decision from the old digest.
        jdbc.update(
                "UPDATE content_level_drafts SET name='Changed history draft' WHERE release_id=?",
                draft);
        JsonNode changed = historyPage(admin, path, draftIndex, 1);
        assertHistoryQueryBudget(true);
        JsonNode item = changed.get("items").get(0);
        assertThat(item.get("contentDigest").asText()).isNotEqualTo(draftDigest);
        assertThat(item.get("textRightsStatus").asText()).isEqualTo("PENDING");
        assertThat(item.get("textRightsDecisionId").isNull()).isTrue();
        assertThat(item.get("offlineAllowed").asBoolean()).isFalse();
    }

    private UUID appendHistoryDecision(
            Actor actor, UUID release, String digest, String status, boolean offline) {
        UUID id = UUID.randomUUID();
        jdbc.update(
                """
INSERT INTO release_distribution_decisions(id,release_id,content_digest,status,offline_allowed,evidence_reference,reason,actor_id)
VALUES (?,?,?,?,?,'synthetic history','test',?)
""",
                id,
                release,
                digest,
                status,
                offline,
                actor.id());
        return id;
    }

    private JsonNode historyPage(Actor admin, String path, int page, int size) throws Exception {
        clearInvocations(jdbc);
        return json.readTree(
                mvc.perform(
                                get(path)
                                        .param("page", String.valueOf(page))
                                        .param("size", String.valueOf(size))
                                        .header("Authorization", "Bearer " + admin.token()))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString());
    }

    private void assertHistoryQueryBudget(boolean includesDraft) {
        verify(jdbc, times(1))
                .query(
                        contains("WITH selected AS MATERIALIZED"),
                        any(RowMapper.class),
                        any(Object[].class));
        verify(jdbc, times(includesDraft ? 1 : 0))
                .queryForObject(
                        contains("SELECT jsonb_build_object("),
                        eq(String.class),
                        any(Object[].class));
        verify(jdbc, times(includesDraft ? 1 : 0))
                .query(
                        contains(
                                "SELECT id,status,offline_allowed FROM"
                                        + " release_distribution_decisions"),
                        any(RowMapper.class),
                        any(Object[].class));
        verify(jdbc, never())
                .query(
                        contains("SELECT d.release_id,d.level_id,d.row_version"),
                        any(RowMapper.class),
                        any(Object[].class));
        verify(jdbc, never())
                .query(
                        contains("SELECT w.word_id,w.hanzi,cardinality"),
                        any(RowMapper.class),
                        any(Object[].class));
        verify(jdbc, never())
                .query(
                        contains("SELECT l.word_id,l.position,l.character_id"),
                        any(RowMapper.class),
                        any(Object[].class));
        verify(jdbc, never())
                .query(
                        contains("SELECT cr.character_id,cr.character_revision_no"),
                        any(RowMapper.class),
                        any(Object[].class));
        verify(jdbc, never())
                .query(
                        contains("SELECT a.id,a.row_version,a.status"),
                        any(RowMapper.class),
                        any(Object[].class));
    }
}
