package com.laoban.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Testcontainers
@SpringBootTest(
        properties = {
            "identity.enabled=true",
            "media.storage.enabled=true",
            "identity.otp-secret=synthetic-test-key-not-for-production-123",
            "identity.jwt-secret=synthetic-jwt-key-distinct-from-otp-456"
        })
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ReleaseSecurityRegressionTest extends ReleaseRegressionTestSupport {
    private static final Path ROOT = temporaryRoot();

    @Container
    static final PostgreSQLContainer<?> db = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void config(DynamicPropertyRegistry registry) {
        registry.add("DB_URL", db::getJdbcUrl);
        registry.add("DB_USERNAME", db::getUsername);
        registry.add("DB_PASSWORD", db::getPassword);
        registry.add("media.storage.root", ROOT::toString);
    }

    @Test
    void literalSearchAndControlCharactersNeverBypassReleaseScope() throws Exception {
        var p = initial("圡");
        publish(p);
        for (String route : List.of("/api/v1/search", "/api/v1/words", "/api/v1/characters")) {
            for (String keyword : List.of("%", "_", "' OR 1=1 --")) {
                mvc.perform(get(route).param("releaseId", p.draft()).param("keyword", keyword))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.totalElements").value(0))
                        .andExpect(jsonPath("$.items").isEmpty());
            }
            mvc.perform(
                            get(route)
                                    .param("releaseId", p.draft())
                                    .param("keyword", "a" + (char) 0 + "b"))
                    .andExpect(status().isBadRequest());
            mvc.perform(get(route).param("releaseId", p.draft()).param("keyword", "a\nb"))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(get("/api/v1/search").param("releaseId", p.draft()).param("keyword", "圡圡"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].id").value(p.fixture().wordId()));
    }

    @Test
    void equalScoresAndCrossReleaseDuplicatesHaveStableHttpPages() throws Exception {
        String keyword = "R06 unique tie";
        var a = createFixture("圢", null, null, keyword);
        var b = createFixture("圣", null, null, keyword);
        var c = createFixture("圤", null, null, keyword);
        var first = prepare(a, a.firstDraft(), null);
        publish(first);
        // Test-only membership of the same stable word in another managed draft.
        assertThat(
                        jdbc.update(
                                """
INSERT INTO release_words(release_id,word_id,revision_no)
SELECT ?,word_id,revision_no FROM release_words WHERE release_id=?
""",
                                UUID.fromString(b.firstDraft()),
                                UUID.fromString(first.draft())))
                .isEqualTo(1);
        assertThat(
                        jdbc.update(
                                """
UPDATE content_level_drafts SET target_vocabulary_count=2,row_version=row_version+1
WHERE release_id=?
""",
                                UUID.fromString(b.firstDraft())))
                .isEqualTo(1);
        publish(prepare(b, b.firstDraft(), null));
        publish(prepare(c, c.firstDraft(), null));

        List<String> expected = new ArrayList<>();
        for (int pass = 0; pass < 2; pass++) {
            List<String> seen = new ArrayList<>();
            for (int page = 0; page < 3; page++) {
                var response =
                        mvc.perform(
                                        get("/api/v1/search")
                                                .param("keyword", keyword)
                                                .param("type", "WORD")
                                                .param("size", "1")
                                                .param("page", String.valueOf(page)))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.totalElements").value(3))
                                .andExpect(jsonPath("$.totalPages").value(3))
                                .andExpect(jsonPath("$.items.length()").value(1))
                                .andExpect(jsonPath("$.items[0].matchType").value("VI_EXACT"))
                                .andReturn()
                                .getResponse();
                seen.add(
                        json.readTree(response.getContentAsString())
                                .get("items")
                                .get(0)
                                .get("id")
                                .asText());
            }
            assertThat(seen).containsExactlyInAnyOrder(a.wordId(), b.wordId(), c.wordId());
            if (pass == 0) {
                expected.addAll(seen);
            } else {
                assertThat(seen).containsExactlyElementsOf(expected);
            }
        }
        mvc.perform(
                        get("/api/v1/search")
                                .param("keyword", keyword)
                                .param("type", "WORD")
                                .param("size", "1")
                                .param("page", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(
                        get("/api/v1/search")
                                .param("keyword", keyword)
                                .param("type", "WORD")
                                .param("releaseId", b.firstDraft()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    void publicMediaFailsClosedForEveryIneligibleStateIncludingConditionalGet() throws Exception {
        var p = initial("圥");
        var f = p.fixture();
        String admin = f.admin();
        String etag = "\"" + sha(f.audioBytes()) + "\"";
        deniedMedia(f.audio(), etag); // eligible bytes, draft-only reference
        UUID pending = uploadFixture(admin, f.audioBytes(), "MP3", "NATIVE", "R06 pending");
        deniedMedia(pending, etag);
        publish(p);
        mvc.perform(get(f.mediaPath())).andExpect(status().isOk());
        mvc.perform(get(f.mediaPath()).header("If-None-Match", etag))
                .andExpect(status().isNotModified());

        // Defense-in-depth: simulate an already referenced asset reverting to pending rights.
        // The application has no API for reverting to PENDING.
        assertThat(
                        jdbc.update(
                                """
UPDATE media_assets SET rights_status='PENDING',rights_by=NULL,rights_at=NULL,rights_reason=NULL
WHERE id=?
""",
                                f.audio()))
                .isEqualTo(1);
        deniedMedia(f.audio(), etag);
        mediaDecision(admin, f.audio(), "rights", "CLEARED");
        mediaDecision(admin, f.audio(), "review", "REJECTED");
        deniedMedia(f.audio(), etag);
        mvc.perform(get("/api/v1/words/" + f.wordId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.audio").isEmpty());
        mediaDecision(admin, f.audio(), "review", "APPROVED");
        mediaDecision(admin, f.audio(), "rights", "RESTRICTED");
        deniedMedia(f.audio(), etag);
        mediaDecision(admin, f.audio(), "rights", "CLEARED");

        // New revision references a different asset with the same verified bytes.
        UUID replacementAudio =
                uploadFixture(admin, f.audioBytes(), "MP3", "NATIVE", "R06 new asset");
        approve(admin, replacementAudio);
        var draft =
                call(admin, "POST", f.levelPath() + "/drafts", Map.of("version", "release-2"), 201);
        String next = draft.get("draftId").asText();
        var word =
                call(
                        admin,
                        "GET",
                        "/api/v1/admin/words/" + f.wordId() + "?draftId=" + next,
                        null,
                        200);
        call(
                admin,
                "PUT",
                "/api/v1/admin/words/" + f.wordId() + "/audio",
                Map.of(
                        "draftId",
                        next,
                        "expectedRevisionNo",
                        word.get("revisionNo").asInt(),
                        "items",
                        List.of(
                                Map.of(
                                        "assetId",
                                        replacementAudio,
                                        "reading",
                                        "chángcháng",
                                        "locale",
                                        "cmn",
                                        "isDefault",
                                        true))),
                200);
        publish(prepare(f, next, p.draft()));
        deniedMedia(f.audio(), etag); // only referenced by the retired release
        String newPath = "/api/v1/media/" + replacementAudio + "/content";
        mvc.perform(get(newPath)).andExpect(status().isOk());
        call(
                admin,
                "POST",
                "/api/v1/admin/media/" + replacementAudio + "/archive",
                Map.of("reason", "R06 archive", "expectedRowVersion", rowVersion(replacementAudio)),
                200);
        deniedMedia(replacementAudio, etag);
        deniedMedia(UUID.randomUUID(), etag);
    }

    private long rowVersion(UUID asset) {
        return jdbc.queryForObject(
                "SELECT row_version FROM media_assets WHERE id=?", Long.class, asset);
    }

    private void mediaDecision(String admin, UUID asset, String type, String decision)
            throws Exception {
        call(
                admin,
                "POST",
                "/api/v1/admin/media/" + asset + "/" + type,
                Map.of(
                        "decision",
                        decision,
                        "reason",
                        "Synthetic R06",
                        "expectedRowVersion",
                        rowVersion(asset)),
                200);
    }

    private void deniedMedia(UUID id, String etag) throws Exception {
        String path = "/api/v1/media/" + id + "/content";
        for (String condition : List.of("", etag, "W/" + etag, "*")) {
            var request = get(path);
            if (!condition.isEmpty()) {
                request.header("If-None-Match", condition);
            }
            var result =
                    mvc.perform(request).andExpect(status().isNotFound()).andReturn().getResponse();
            assertThat(result.getHeader("ETag")).isNull();
            assertThat(result.getContentAsString())
                    .doesNotContain(
                            ROOT.toString(),
                            "storageKey",
                            "rights_status",
                            "sha256",
                            "sourceReference");
        }
    }

    @Test
    void previouslyIssuedAdminTokensCannotAccessReleaseRoutesAfterSuspensionOrDeletion()
            throws Exception {
        var p = initial("圦");
        var f = p.fixture();
        String path = "/api/v1/admin/releases/" + p.draft();
        String level = f.levelPath();
        var routes =
                List.of(
                        "GET " + path,
                        "GET " + level + "/releases",
                        "PATCH " + path + "/version",
                        "POST " + path + "/text-rights",
                        "POST " + level + "/publish-validation",
                        "POST " + level + "/publish",
                        "POST " + level + "/rollback");
        mvc.perform(get(path).header("Authorization", "Bearer " + f.admin()))
                .andExpect(status().isOk());
        for (String state : List.of("SUSPENDED", "DELETED")) {
            String formerAdmin = token("ADMIN");
            UUID actor =
                    UUID.fromString(
                            json.readTree(
                                            Base64.getUrlDecoder()
                                                    .decode(formerAdmin.split("\\.")[1]))
                                    .get("sub")
                                    .asText());
            mvc.perform(get(path).header("Authorization", "Bearer " + formerAdmin))
                    .andExpect(status().isOk());
            if (state.equals("DELETED")) {
                jdbc.update(
                        "UPDATE identity_users SET"
                            + " status='DELETED',deleted_at=now(),password_hash=NULL WHERE id=?",
                        actor);
            } else {
                jdbc.update("UPDATE identity_users SET status='SUSPENDED' WHERE id=?", actor);
            }
            for (String route : routes) {
                String[] parts = route.split(" ", 2);
                var denied =
                        mvc.perform(
                                        request(HttpMethod.valueOf(parts[0]), parts[1])
                                                .header("Authorization", "Bearer " + formerAdmin)
                                                .contentType("application/json")
                                                .content(json.writeValueAsBytes(p.body())))
                                .andReturn()
                                .getResponse();
                assertThat(denied.getStatus()).as(state + " " + route).isIn(401, 403);
            }
        }
        assertThat(
                        jdbc.queryForObject(
                                "SELECT status FROM catalog_releases WHERE id=?",
                                String.class,
                                UUID.fromString(p.draft())))
                .isEqualTo("DRAFT");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM catalog_release_seals WHERE release_id=?",
                                Long.class,
                                UUID.fromString(p.draft())))
                .isZero();
    }

    @Test
    void sealedMembershipAndHistoryRejectInsertUpdateMoveAndDelete() throws Exception {
        var p = initial("圧");
        publish(p);
        UUID sealed = UUID.fromString(p.draft());
        var next =
                call(
                        p.fixture().admin(),
                        "POST",
                        p.fixture().levelPath() + "/drafts",
                        Map.of("version", "release-2"),
                        201);
        UUID other = UUID.fromString(next.get("draftId").asText());
        for (String table :
                List.of(
                        "release_words",
                        "release_word_topics",
                        "published_level_snapshots",
                        "published_topic_snapshots",
                        "release_character_revisions",
                        "content_topic_drafts",
                        "catalog_release_seals",
                        "content_level_drafts")) {
            String before = snapshot(table, sealed);
            assertThat(before).as(table).isNotEqualTo("[]");
            String otherBefore = snapshot(table, other);
            boolean uniqueHistory =
                    table.equals("catalog_release_seals") || table.equals("content_level_drafts");
            rejected(
                    "INSERT INTO " + table + " SELECT * FROM " + table + " WHERE release_id=?",
                    uniqueHistory ? "23505" : "P0001",
                    sealed);
            rejected(
                    "UPDATE " + table + " SET release_id=release_id WHERE release_id=?",
                    "P0001",
                    sealed);
            rejected(
                    "UPDATE " + table + " SET release_id=? WHERE release_id=?",
                    "P0001",
                    other,
                    sealed);
            rejected("DELETE FROM " + table + " WHERE release_id=?", "P0001", sealed);
            assertThat(snapshot(table, sealed)).as(table).isEqualTo(before);
            assertThat(snapshot(table, other)).as(table + " target").isEqualTo(otherBefore);
        }
        // Rights are intentionally append-only, not frozen to the original clearance.
        var current =
                call(p.fixture().admin(), "GET", "/api/v1/admin/releases/" + p.draft(), null, 200);
        call(
                p.fixture().admin(),
                "POST",
                "/api/v1/admin/releases/" + p.draft() + "/text-rights",
                Map.of(
                        "contentDigest",
                        p.contentDigest(),
                        "expectedDecisionId",
                        current.get("textRightsDecisionId").asText(),
                        "status",
                        "RESTRICTED",
                        "offlineAllowed",
                        false,
                        "evidenceReference",
                        "Synthetic",
                        "reason",
                        "R06 append-only"),
                201);
        mvc.perform(get("/api/v1/words/" + p.fixture().wordId())).andExpect(status().isNotFound());
    }

    private String snapshot(String table, UUID release) {
        return jdbc.queryForObject(
                "SELECT coalesce(jsonb_agg(to_jsonb(t) ORDER BY"
                        + " to_jsonb(t)::text),'[]'::jsonb)::text FROM "
                        + table
                        + " t WHERE release_id=?",
                String.class,
                release);
    }

    private void rejected(String sql, String state, Object... args) {
        assertThatThrownBy(() -> jdbc.update(sql, args))
                .isInstanceOf(DataAccessException.class)
                .satisfies(
                        error -> {
                            Throwable root = error;
                            while (root.getCause() != null) {
                                root = root.getCause();
                            }
                            assertThat(root).isInstanceOf(SQLException.class);
                            assertThat(((SQLException) root).getSQLState())
                                    .as(sql)
                                    .isEqualTo(state);
                        });
    }

    @AfterAll
    static void cleanup() throws IOException {
        cleanupRoot(ROOT);
    }
}
