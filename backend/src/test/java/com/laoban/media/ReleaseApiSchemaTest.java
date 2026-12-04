package com.laoban.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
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
class ReleaseApiSchemaTest extends ReleaseRegressionTestSupport {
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

    private JsonNode adminContract;
    private JsonNode publicContract;
    private final Set<String> checkedAdmin = new HashSet<>();
    private final Set<String> checkedPublic = new HashSet<>();

    private static final Set<String> ADMIN =
            Set.of(
                    "GET /api/v1/admin/releases/{id}",
                    "GET /api/v1/admin/levels/{id}/releases",
                    "PATCH /api/v1/admin/releases/{id}/version",
                    "POST /api/v1/admin/releases/{id}/text-rights",
                    "POST /api/v1/admin/levels/{id}/publish-validation",
                    "POST /api/v1/admin/levels/{id}/publish",
                    "POST /api/v1/admin/levels/{id}/rollback");

    @Override
    JsonNode call(String token, String method, String path, Object body, int code)
            throws Exception {
        String template =
                path.replaceAll(
                        "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}",
                        "{id}");
        String key = method + " " + template;
        if (adminContract == null || !ADMIN.contains(key)) {
            return super.call(token, method, path, body, code);
        }
        var request =
                request(HttpMethod.valueOf(method), path)
                        .header("Authorization", "Bearer " + token);
        if (body != null) {
            request.contentType("application/json").content(json.writeValueAsBytes(body));
        }
        var result = mvc.perform(request).andExpect(status().is(code)).andReturn().getResponse();
        String mime = code < 400 ? "application/json" : "application/problem+json";
        assertThat(result.getContentType()).startsWith(mime);
        var payload = json.readTree(result.getContentAsString());
        OpenApiResponseAssertions.response(adminContract, method, template, code, mime, payload);
        if (code < 400) {
            checkedAdmin.add(key);
        }
        return payload;
    }

    @Test
    void actualHttpResponsesConformToAllEighteenTask08Operations() throws Exception {
        adminContract = OpenApiResponseAssertions.contract(json, "content-management");
        publicContract = OpenApiResponseAssertions.contract(json, "catalog");
        var p = initial("圳");
        publish(p);
        var f = p.fixture();
        String level = "/api/v1/levels/" + f.levelId();
        String word = "/api/v1/words/" + f.wordId();
        String character = "/api/v1/characters/" + f.charId();

        publicJson("/api/v1/levels", get("/api/v1/levels"));
        publicJson("/api/v1/levels/{id}", get(level));
        publicJson("/api/v1/topics", get("/api/v1/topics").param("levelId", f.levelId()));
        publicJson("/api/v1/words", get("/api/v1/words").param("releaseId", p.draft()));
        publicJson("/api/v1/words/{id}", get(word).param("releaseId", p.draft()));
        publicJson("/api/v1/levels/{id}/release", get(level + "/release"));
        publicJson("/api/v1/characters", get("/api/v1/characters").param("releaseId", p.draft()));
        publicJson("/api/v1/characters/{id}", get(character).param("releaseId", p.draft()));
        publicJson(
                "/api/v1/characters/{id}/words",
                get(character + "/words").param("releaseId", p.draft()));
        publicJson(
                "/api/v1/search",
                get("/api/v1/search").param("keyword", "圳圳").param("releaseId", p.draft()));
        publicJson(
                "/api/v1/media/{assetId}/content", get("/api/v1/media/" + f.stroke() + "/content"));

        var audio =
                mvc.perform(get(f.mediaPath()))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse();
        assertThat(audio.getContentType()).isEqualTo("audio/mpeg");
        assertThat(audio.getContentAsByteArray()).isEqualTo(f.audioBytes());
        OpenApiResponseAssertions.binary(
                publicContract,
                "/api/v1/media/{assetId}/content",
                "audio/mpeg",
                audio.getContentAsByteArray());
        assertThat(audio.getHeader("ETag")).isEqualTo("\"" + sha(f.audioBytes()) + "\"");
        var conditional =
                mvc.perform(get(f.mediaPath()).header("If-None-Match", audio.getHeader("ETag")))
                        .andExpect(status().isNotModified())
                        .andReturn()
                        .getResponse();
        assertThat(conditional.getContentAsByteArray()).isEmpty();
        assertThat(
                        publicContract
                                .path("paths")
                                .path("/api/v1/media/{assetId}/content")
                                .path("get")
                                .path("responses")
                                .has("304"))
                .isTrue();

        var second = replacement(p, "release-2");
        publish(second);
        call(f.admin(), "GET", f.levelPath() + "/releases", null, 200);
        call(
                f.admin(),
                "POST",
                f.levelPath() + "/rollback",
                Map.of(
                        "targetReleaseId",
                        p.draft(),
                        "expectedActiveReleaseId",
                        second.draft(),
                        "reason",
                        "Contract rollback"),
                200);

        call(f.admin(), "POST", f.levelPath() + "/publish", p.body(), 409);
        call(f.admin(), "GET", "/api/v1/admin/releases/" + UUID.randomUUID(), null, 404);

        problem("/api/v1/search", get("/api/v1/search").param("keyword", ""), 400);
        problem("/api/v1/characters/{id}", get("/api/v1/characters/" + UUID.randomUUID()), 404);
        problem(
                "/api/v1/media/{assetId}/content",
                get("/api/v1/media/" + UUID.randomUUID() + "/content"),
                404);
        assertThat(checkedAdmin).containsExactlyInAnyOrderElementsOf(ADMIN);
        var publicPaths = new HashSet<String>();
        publicContract.path("paths").fieldNames().forEachRemaining(publicPaths::add);
        assertThat(checkedPublic).containsExactlyInAnyOrderElementsOf(publicPaths).hasSize(11);
    }

    private void publicJson(String template, MockHttpServletRequestBuilder request)
            throws Exception {
        var result = mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse();
        assertThat(result.getContentType()).startsWith("application/json");
        OpenApiResponseAssertions.response(
                publicContract,
                "GET",
                template,
                200,
                "application/json",
                json.readTree(result.getContentAsString()));
        checkedPublic.add(template);
    }

    private void problem(String template, MockHttpServletRequestBuilder request, int code)
            throws Exception {
        var result = mvc.perform(request).andExpect(status().is(code)).andReturn().getResponse();
        assertThat(result.getContentType()).startsWith("application/problem+json");
        OpenApiResponseAssertions.response(
                publicContract,
                "GET",
                template,
                code,
                "application/problem+json",
                json.readTree(result.getContentAsString()));
    }

    @Test
    void schemaAssertionsRejectMissingNestedFieldsWrongTypesAndInvalidReferences()
            throws Exception {
        var document = OpenApiResponseAssertions.contract(json, "catalog");
        var schema = document.path("components").path("schemas").path("SearchPage");
        String valid =
                """
{"items":[],"page":0,"size":1,"totalElements":0,"totalPages":0}
""";
        OpenApiResponseAssertions.validate(document, schema, json.readTree(valid), "$");
        for (String invalid :
                Set.of(
                        valid.replace("\"page\":0,", ""),
                        valid.replace("\"size\":1", "\"size\":\"1\""),
                        valid.replace("\"size\":1", "\"size\":101"),
                        valid.replace("\"items\":[]", "\"items\":[{\"type\":\"WORD\"}]"))) {
            assertThatThrownBy(
                            () ->
                                    OpenApiResponseAssertions.validate(
                                            document, schema, json.readTree(invalid), "$"))
                    .isInstanceOf(AssertionError.class);
        }
        var unresolved = json.readTree("{\"$ref\":\"#/components/schemas/DoesNotExist\"}");
        assertThatThrownBy(
                        () ->
                                OpenApiResponseAssertions.validate(
                                        document, unresolved, json.readTree(valid), "$"))
                .isInstanceOf(AssertionError.class);
    }

    @AfterAll
    static void cleanup() throws IOException {
        cleanupRoot(ROOT);
    }
}
