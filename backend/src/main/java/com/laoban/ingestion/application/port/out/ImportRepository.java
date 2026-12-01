package com.laoban.ingestion.application.port.out;
import com.laoban.ingestion.domain.ImportJob;
import com.laoban.ingestion.application.model.ImportSubmission;
import com.laoban.content.application.model.ContentPage;
import java.util.*;
public interface ImportRepository {
    record Existing(ImportJob job,String payloadHash){}
    Optional<Existing> byKey(UUID actor,UUID key);
    boolean insert(UUID id,UUID actor,UUID key,String hash,ImportSubmission submission);
    void stage(UUID id,List<String> items);
    Optional<ImportJob> find(UUID id,boolean lock);
    ContentPage<ImportJob> list(int page,int size);
}
