package com.laoban.ingestion.application.port.in;
import com.laoban.ingestion.domain.ImportJob;
import com.laoban.content.application.model.ContentPage;
import java.util.UUID;
import java.util.List;
import com.laoban.ingestion.application.model.SourceMapping;
public interface ImportService {
    ImportJob submit(UUID actor,UUID idempotencyKey,byte[] payload);
    ImportJob get(UUID id);
    SourceMapping sourceMapping(UUID actor, String sourceName, String sourceId);
    List<SourceMapping> sourceMappings(UUID actor, UUID job);
    ContentPage<ImportJob> list(int page,int size);
}
