package com.laoban.ingestion.domain;
import java.time.Instant;
import java.util.UUID;
public record ImportJob(UUID id,UUID actorId,UUID draftId,String schemaVersion,String mode,String sourceName,String licenseReference,
        Status status,int totalItems,int validItems,int invalidItems,int warningItems,int committedItems,Long validatedDraftVersion,int attempt,
        String lastError,Instant createdAt,Instant startedAt,Instant completedAt){
    public enum Status { RECEIVED, VALIDATION_FAILED, VALIDATED, QUEUED, PROCESSING, COMPLETED, FAILED, CANCELLED }
}
