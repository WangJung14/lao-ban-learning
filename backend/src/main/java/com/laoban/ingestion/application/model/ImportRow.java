package com.laoban.ingestion.application.model;

import com.laoban.content.domain.WordContent;
import java.util.List;
import java.util.UUID;

public record ImportRow(WordContent content, List<UUID> topicIds, String sourceId) {

    public ImportRow {
        topicIds = List.copyOf(topicIds);
    }

    public ImportRow(WordContent content, List<UUID> topicIds) {
        this(content, topicIds, null);
    }
}
