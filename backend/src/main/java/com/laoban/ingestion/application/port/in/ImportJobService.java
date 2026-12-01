package com.laoban.ingestion.application.port.in;
import com.laoban.ingestion.domain.ImportJob;
import java.util.UUID;
public interface ImportJobService {
    ImportJob apply(UUID actor,UUID job);
    ImportJob retry(UUID actor,UUID job);
    ImportJob cancel(UUID actor,UUID job);
}
