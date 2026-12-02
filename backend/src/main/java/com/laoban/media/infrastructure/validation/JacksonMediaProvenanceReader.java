package com.laoban.media.infrastructure.validation;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.laoban.media.application.port.out.MediaProvenanceReader;
import org.springframework.stereotype.Component;
import java.util.Map;

@Component
public final class JacksonMediaProvenanceReader implements MediaProvenanceReader {
    private final ObjectMapper json;

    public JacksonMediaProvenanceReader(ObjectMapper json) {
        this.json = json;
    }

    @Override
    public Map<String, Object> read(String raw) {
        try {
            return json.readerFor(new TypeReference<Map<String, Object>>() {})
                .with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .readValue(raw);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Invalid persisted provenance", e);
        }
    }
}
