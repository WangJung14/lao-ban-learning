package com.laoban.ingestion.application.port.out;
import com.laoban.ingestion.domain.ImportJob;
import com.laoban.ingestion.application.model.ImportSubmission;
import com.laoban.ingestion.application.model.SourceMapping;
import com.laoban.content.application.model.ContentPage;
import java.util.*;
public interface ImportRepository {
    record Existing(ImportJob job,String payloadHash){}
    Optional<Existing> byKey(UUID actor,UUID key);
    boolean insert(UUID id,UUID actor,UUID key,String hash,ImportSubmission submission);
    void stage(UUID id,List<String> items);
    Optional<ImportJob> find(UUID id,boolean lock);
    ContentPage<ImportJob> list(int page,int size);
    record StagedRow(int row,String raw){}
    List<StagedRow> items(UUID job);
    void storeDiagnostics(UUID job,com.laoban.ingestion.application.model.ImportRowReport report);
    void finishValidation(UUID job,long draftVersion,int valid,int invalid,int warnings);
    ContentPage<com.laoban.ingestion.application.model.ImportRowReport> diagnostics(UUID job,int page,int size);
    void queue(UUID job,UUID actor);
    void cancel(UUID job);
    Optional<UUID> lockNext();
    Optional<UUID> lockExhausted();
    void claim(UUID job,UUID claim);
    Optional<ImportJob> lockClaim(UUID job,UUID claim,boolean requireLiveLease);
    Optional<SourceMapping> sourceMapping(String sourceName, String sourceId);
    List<SourceMapping> sourceMappings(UUID job);
    boolean insertSourceMapping(String sourceName, String sourceId, UUID wordId,
                                int revisionNo, UUID job, int row);
    void complete(UUID job);
    void fail(UUID job,String reason);
}
