package com.laoban.content.domain;
import java.util.UUID;
import java.time.Instant;
public record WordRevision(UUID wordId,int revisionNo,WordContent content,Instant createdAt,UUID createdBy) {}
