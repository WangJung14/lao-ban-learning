package com.laoban.media;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class MediaDraftContractTest {

    @Test
    void plannedOperationsAreNotAdvertisedAsLiveAndRequireBearer() throws Exception {
        var path = Path.of("..", "contracts/drafts/media-management.openapi.json");
        if (!Files.exists(path)) {
            path = Path.of("contracts/drafts/media-management.openapi.json");
        }
        var document = new ObjectMapper().readTree(Files.readString(path));
        assertThat(document.path("openapi").asText()).isEqualTo("3.0.3");
        assertThat(document.path("info").path("version").asText()).endsWith("-draft");
        int operations = 0;
        var paths = document.path("paths").fields();
        while (paths.hasNext()) {
            var route = paths.next();
            assertThat(route.getKey()).startsWith("/api/v1/admin/");
            var methods = route.getValue().fields();
            while (methods.hasNext()) {
                var method = methods.next();
                if (Set.of("get", "post", "put").contains(method.getKey())) {
                    operations++;
                    assertThat(method.getValue().path("security").get(0).has("bearerAuth")).isTrue();
                    assertThat(method.getValue().path("responses").has("409")).isTrue();
                }
            }
        }
        assertThat(operations).isEqualTo(16);
    }
}
