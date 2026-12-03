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
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CatalogTest {
    @Container static final PostgreSQLContainer<?> db=new PostgreSQLContainer<>("postgres:17-alpine");
    @DynamicPropertySource static void config(DynamicPropertyRegistry r){
        r.add("DB_URL",db::getJdbcUrl); r.add("DB_USERNAME",db::getUsername); r.add("DB_PASSWORD",db::getPassword);
    }
    @Autowired MockMvc mvc;
    private static final String LEVEL="00000000-0000-4000-8000-000000000002";
    @Test void publishedLevelsAndTopics() throws Exception {
        mvc.perform(get("/api/v1/levels")).andExpect(status().isOk()).andExpect(jsonPath("$[0].wordCount").value(20));
        mvc.perform(get("/api/v1/levels/"+LEVEL)).andExpect(status().isOk()).andExpect(jsonPath("$.publishedVersion").value("demo-1"));
        mvc.perform(get("/api/v1/topics").param("levelId",LEVEL)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(5));
    }
    @Test void searchUnicodeAndPinyin() throws Exception {
        for(String term:new String[]{"学习","hoc tap","HỌC TẬP"}){
            mvc.perform(get("/api/v1/words").param("keyword",term)).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.items[0].hanzi").value("学习"));
        }
        // Literal substring search includes xuexiao as well as xuexi.
        for(String term:new String[]{"xué xí","XUEXI"}){
            mvc.perform(get("/api/v1/words").param("keyword",term)).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.items[0].hanzi").value("学习"))
                .andExpect(jsonPath("$.items[1].hanzi").value("学校"));
        }
    }
    @Test void paginationAndFilter() throws Exception {
        mvc.perform(get("/api/v1/words").param("levelId",LEVEL).param("size","3").param("page","1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(3)).andExpect(jsonPath("$.totalPages").value(7));
        mvc.perform(get("/api/v1/words").param("topicId","00000000-0000-4000-8000-000000000012")).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(5));
    }
    @Test void detailAndDraftIsolation() throws Exception {
        mvc.perform(get("/api/v1/words/00000000-0000-4000-8000-000000000108")).andExpect(status().isOk()).andExpect(jsonPath("$.meaningVi").value("Học tập"));
        mvc.perform(get("/api/v1/words/00000000-0000-4000-8000-000000000199")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/words").param("keyword","ban nhap")).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
    }
    @Test void validationAndLiteralSearch() throws Exception {
        mvc.perform(get("/api/v1/words").param("size","101")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/words").param("page","-1")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/words/not-a-uuid")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/words").param("keyword","%")).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/v1/levels/00000000-0000-4000-8000-000000000999")).andExpect(status().isNotFound());
    }
    @Test void queryBoundariesAndUnknownFilters() throws Exception {
        mvc.perform(get("/api/v1/topics")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/topics").param("levelId","00000000-0000-4000-8000-000000000999")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/words").param("keyword","\u0301")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/words").param("keyword","a".repeat(101))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/words").param("keyword","' OR 1=1 --")).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/v1/words").param("page","10001")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/words").param("page","10000").param("size","100")).andExpect(status().isOk())
            .andExpect(jsonPath("$.items.length()").value(0)).andExpect(jsonPath("$.totalElements").value(20));
        mvc.perform(get("/api/v1/words").param("levelId","00000000-0000-4000-8000-000000000999")).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/v1/words").param("topicId","00000000-0000-4000-8000-000000000999")).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
    }
    @Test void publicReadOnly() throws Exception {
        mvc.perform(post("/api/v1/words")).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/words")).andExpect(status().isForbidden());
    }
}
