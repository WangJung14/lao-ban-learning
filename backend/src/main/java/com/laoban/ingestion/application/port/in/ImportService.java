package com.laoban.ingestion.application.port.in;
import com.laoban.ingestion.domain.ImportJob;
import com.laoban.content.application.model.ContentPage;
import java.util.UUID;
public interface ImportService {
    ImportJob submit(UUID actor,UUID idempotencyKey,byte[] payload);
    ImportJob get(UUID id);
    ContentPage<ImportJob> list(int page,int size);
}
