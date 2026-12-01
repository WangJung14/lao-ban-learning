package com.laoban.ingestion.domain;
import java.time.Instant;
import java.util.UUID;
public record ImportJob(UUID id,UUID actorId,UUID applyActorId,UUID draftId,String schemaVersion,String mode,String sourceName,String licenseReference,
        Status status,int totalItems,int validItems,int invalidItems,int warningItems,int committedItems,Long validatedDraftVersion,int attempt,
        String lastError,Instant createdAt,Instant startedAt,Instant completedAt){
    public enum Status { RECEIVED, VALIDATION_FAILED, VALIDATED, QUEUED, PROCESSING, COMPLETED, FAILED, CANCELLED }
    public boolean canApply(){return status==Status.VALIDATED && invalidItems==0 && validItems==totalItems && validatedDraftVersion!=null;}
    public boolean canRetry(){return status==Status.FAILED && attempt<3 && invalidItems==0 && validatedDraftVersion!=null;}
    public boolean canCancel(){return status==Status.RECEIVED||status==Status.VALIDATION_FAILED||status==Status.VALIDATED||status==Status.QUEUED||status==Status.FAILED;}
}
