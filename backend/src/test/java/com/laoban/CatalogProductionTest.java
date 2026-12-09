package com.laoban;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.UUID;

@Testcontainers
@SpringBootTest(properties = {"identity.enabled=true", "offline.package.enabled=true"})
@AutoConfigureMockMvc
@ActiveProfiles("prod")
class CatalogProductionTest {
    @Container
    static final PostgreSQLContainer<?> db = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void config(DynamicPropertyRegistry r) {
        r.add("DB_URL", db::getJdbcUrl);
        r.add("DB_USERNAME", db::getUsername);
        r.add("DB_PASSWORD", db::getPassword);
    }

    @Autowired MockMvc mvc;

    @Test
    void productionHasNoDemoDataAndNoAdminAccess() throws Exception {
        mvc.perform(get("/api/v1/levels"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/v1/words"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/v1/status")).andExpect(status().isForbidden());
        mvc.perform(get("/v3/api-docs")).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/words")).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/audit-logs")).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/admin/imports").contentType("application/json").content("{}"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/status")).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/me")).andExpect(status().isForbidden());
        mvc.perform(
                        post("/api/v1/auth/register")
                                .contentType("application/json")
                                .content("{\"email\":\"user@example.test\"}"))
                .andExpect(status().isForbidden());
    }

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping handlerMapping;

    @Test
    void productionDoesNotRegisterAnyReleaseAdminHandler() throws Exception {
        var routes =
                List.of(
                        "GET /api/v1/admin/releases/{id}",
                        "GET /api/v1/admin/levels/{id}/releases",
                        "PATCH /api/v1/admin/releases/{id}/version",
                        "POST /api/v1/admin/releases/{id}/text-rights",
                        "POST /api/v1/admin/levels/{id}/publish-validation",
                        "POST /api/v1/admin/levels/{id}/publish",
                        "POST /api/v1/admin/levels/{id}/rollback",
                        "GET /api/v1/admin/media/{id}/offline-rights",
                        "POST /api/v1/admin/media/{id}/offline-rights",
                        "POST /api/v1/admin/releases/{id}/offline-package",
                        "GET /api/v1/offline/levels/{id}/package",
                        "GET /api/v1/offline/packages/{id}/content");
        for (var mapping : handlerMapping.getHandlerMethods().keySet()) {
            if (mapping.getPathPatternsCondition() != null) {
                for (String path : mapping.getPathPatternsCondition().getPatternValues()) {
                    for (var method : mapping.getMethodsCondition().getMethods()) {
                        assertThat(routes).doesNotContain(method.name() + " " + path);
                    }
                }
            }
        }
        String id = UUID.randomUUID().toString();
        for (String route : routes) {
            String[] parts = route.split(" ", 2);
            var response =
                    mvc.perform(
                                    request(
                                                    HttpMethod.valueOf(parts[0]),
                                                    parts[1].replace("{id}", id))
                                            .contentType("application/json")
                                            .content("{}"))
                            .andReturn()
                            .getResponse();
            assertThat(response.getStatus()).as(route).isIn(401, 403);
        }
    }
}
