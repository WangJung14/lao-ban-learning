package com.laoban.ingestion.application.model;
import com.laoban.content.domain.WordContent;
import java.util.*;
public record ImportRow(WordContent content,List<UUID> topicIds) {
    public ImportRow {topicIds=List.copyOf(topicIds);}
}
