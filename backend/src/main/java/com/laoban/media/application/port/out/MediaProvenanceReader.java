package com.laoban.media.application.port.out;

import java.util.Map;

public interface MediaProvenanceReader {
    Map<String, Object> read(String json);
}
