package com.laoban.ingestion.application.port.in;
import com.laoban.ingestion.domain.ImportJob;
import com.laoban.ingestion.application.model.ImportRowReport;
import com.laoban.content.application.model.ContentPage;
import java.util.UUID;
public interface ImportValidationService {
    ImportJob validate(UUID actor,UUID job);
    ContentPage<ImportRowReport> diagnostics(UUID job,int page,int size);
}
