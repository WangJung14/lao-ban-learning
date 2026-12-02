package com.laoban.ingestion.application.model;

import java.util.UUID;

/** Original imported revision, not the current mutable draft pointer. */
public record SourceMapping(
        String sourceName,
        String sourceId,
        UUID wordId,
        int revisionNo,
        UUID importJobId,
        int rowNumber,
        String hanzi,
        String pinyin
) {}
