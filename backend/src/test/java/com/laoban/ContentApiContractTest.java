package com.laoban;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Pattern;

@Testcontainers
@SpringBootTest(
        properties = {
            "identity.enabled=true",
            "media.storage.enabled=true",
            "identity.otp-secret=synthetic-test-key-not-for-production-123",
            "identity.jwt-secret=synthetic-jwt-key-distinct-from-otp-456"
        })
@org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
@ActiveProfiles("test")
class ContentApiContractTest {
    @Container
    static final PostgreSQLContainer<?> db = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void config(DynamicPropertyRegistry r) {
        r.add("DB_URL", db::getJdbcUrl);
        r.add("DB_USERNAME", db::getUsername);
        r.add("DB_PASSWORD", db::getPassword);
    }

    @Autowired ObjectMapper json;

    @Autowired org.springframework.test.web.servlet.MockMvc mvc;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping handlerMapping;

    @Test
    void contentOpenApiRoutesMatchControllersAndPostmanRequests() throws Exception {
        var contract =
                json.readTree(
                        Files.readString(
                                repositoryFile("contracts/openapi/content-management.json")));
        var contractOperations = new TreeSet<String>();
        var paths = contract.path("paths").fields();
        while (paths.hasNext()) {
            var path = paths.next();
            var methods = path.getValue().fields();
            while (methods.hasNext()) {
                var method = methods.next();
                if (Set.of("get", "post", "put", "patch", "delete").contains(method.getKey())) {
                    contractOperations.add(
                            method.getKey().toUpperCase(Locale.ROOT) + " " + path.getKey());
                }
            }
        }

        var controllerOperations = new TreeSet<String>();
        for (var mapping : handlerMapping.getHandlerMethods().keySet()) {
            var pathsCondition = mapping.getPathPatternsCondition();
            if (pathsCondition == null) continue;
            for (String path : pathsCondition.getPatternValues()) {
                if (!path.startsWith("/api/v1/admin/") || path.equals("/api/v1/admin/status"))
                    continue;
                mapping.getMethodsCondition()
                        .getMethods()
                        .forEach(method -> controllerOperations.add(method.name() + " " + path));
            }
        }
        assertThat(contractOperations).isNotEmpty().containsExactlyElementsOf(controllerOperations);

        var collection =
                json.readTree(
                        Files.readString(
                                repositoryFile(
                                        "contracts/postman/content-management-local.postman_collection.json")));
        var postmanOperations = new TreeSet<String>();
        collectPostmanOperations(collection.path("item"), postmanOperations);
        assertThat(postmanOperations).isNotEmpty();
        for (String operation : postmanOperations) {
            String[] parts = operation.split(" ", 2);
            assertThat(contractOperations).contains(parts[0] + " " + parts[1]);
        }
    }

    @Test
    void runtimeMediaSwaggerDocumentsBoundedUploadAndPreview() throws Exception {
        var response =
                mvc.perform(
                                org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                        .get("/v3/api-docs"))
                        .andExpect(
                                org.springframework.test.web.servlet.result.MockMvcResultMatchers
                                        .status()
                                        .isOk())
                        .andReturn()
                        .getResponse();
        var paths = json.readTree(response.getContentAsString()).path("paths");
        var init = paths.path("/api/v1/admin/media/uploads").path("post");
        assertThat(init.path("requestBody").path("content").has("application/json")).isTrue();
        assertThat(init.path("responses").has("201")).isTrue();
        var stage = paths.path("/api/v1/admin/media/uploads/{id}/content").path("put");
        assertThat(
                        stage.path("requestBody")
                                .path("content")
                                .path("application/octet-stream")
                                .path("schema")
                                .path("format")
                                .asText())
                .isEqualTo("binary");
        var preview =
                paths.path("/api/v1/admin/media/{id}/preview")
                        .path("get")
                        .path("responses")
                        .path("200")
                        .path("content");
        for (String mime :
                List.of(
                        "audio/mpeg",
                        "image/png",
                        "image/jpeg",
                        "image/webp",
                        "application/json")) {
            assertThat(preview.has(mime)).as(mime).isTrue();
        }
        assertThat(paths.path("/api/v1/admin/words/{id}/media").has("get")).isTrue();
        assertThat(paths.path("/api/v1/admin/characters/{id}/media").has("get")).isTrue();
    }

    @Test
    void publicCatalogContractMatchesRegisteredRoutes() throws Exception {
        var contract =
                json.readTree(Files.readString(repositoryFile("contracts/openapi/catalog.json")));
        var declared = new TreeSet<String>();
        contract.path("paths")
                .fields()
                .forEachRemaining(
                        path ->
                                path.getValue()
                                        .fields()
                                        .forEachRemaining(
                                                method -> {
                                                    if (Set.of(
                                                                    "get", "post", "put", "patch",
                                                                    "delete")
                                                            .contains(method.getKey()))
                                                        declared.add(
                                                                method.getKey()
                                                                                .toUpperCase(
                                                                                        Locale.ROOT)
                                                                        + " "
                                                                        + path.getKey());
                                                }));
        var actual = new TreeSet<String>();
        for (var mapping : handlerMapping.getHandlerMethods().keySet()) {
            if (mapping.getPathPatternsCondition() == null) continue;
            for (String path : mapping.getPathPatternsCondition().getPatternValues()) {
                if (!path.matches("/api/v1/(levels|topics|words|characters|search|media)(/.*)?"))
                    continue;
                mapping.getMethodsCondition()
                        .getMethods()
                        .forEach(method -> actual.add(method.name() + " " + path));
            }
        }
        assertThat(declared).isNotEmpty().containsExactlyElementsOf(actual);
        assertThat(declared).hasSize(11);
    }

    private static Path repositoryFile(String relative) {
        Path fromModule = Path.of("..", relative);
        return Files.exists(fromModule) ? fromModule : Path.of(relative);
    }

    private static void collectPostmanOperations(JsonNode items, Set<String> operations) {
        if (!items.isArray()) return;
        for (JsonNode item : items) {
            JsonNode request = item.path("request");
            if (request.isObject()) {
                JsonNode url = request.path("url");
                String raw = url.isTextual() ? url.asText() : url.path("raw").asText();
                int apiPath = raw.indexOf("/api/v1/admin/");
                if (apiPath >= 0) {
                    String path = raw.substring(apiPath).split("\\?", 2)[0];
                    path = Pattern.compile("\\{\\{[^}]+\\}\\}").matcher(path).replaceAll("{id}");
                    path = path.replaceAll("(/revisions/)\\d+$", "$1{revisionNo}");
                    operations.add(
                            request.path("method").asText().toUpperCase(Locale.ROOT) + " " + path);
                }
            }
            collectPostmanOperations(item.path("item"), operations);
        }
    }
}
