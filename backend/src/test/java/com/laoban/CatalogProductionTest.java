package com.laoban;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers
@SpringBootTest(properties="identity.enabled=true")
@AutoConfigureMockMvc
@ActiveProfiles("prod")
class CatalogProductionTest {
    @Container static final PostgreSQLContainer<?> db=new PostgreSQLContainer<>("postgres:17-alpine");
    @DynamicPropertySource static void config(DynamicPropertyRegistry r){
        r.add("DB_URL",db::getJdbcUrl); r.add("DB_USERNAME",db::getUsername); r.add("DB_PASSWORD",db::getPassword);
    }
    @Autowired MockMvc mvc;
    @Test void productionHasNoDemoDataAndNoAdminAccess() throws Exception {
        mvc.perform(get("/api/v1/levels")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/v1/words")).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/v1/status")).andExpect(status().isForbidden());
        mvc.perform(get("/v3/api-docs")).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/words")).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/audit-logs")).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/admin/imports").contentType("application/json").content("{}")).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/status")).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/me")).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/auth/register").contentType("application/json").content("{\"email\":\"user@example.test\"}")).andExpect(status().isForbidden());
    }
}
