package com.laoban.ingestion.infrastructure.scheduling;
import com.laoban.ingestion.application.port.in.ImportWorker;
import org.springframework.context.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.*;
@Configuration
@Profile("local")
@ConditionalOnProperty(name="identity.enabled",havingValue="true")
@EnableScheduling
public class ImportWorkerScheduler {
    private final ImportWorker worker;
    public ImportWorkerScheduler(ImportWorker worker){this.worker=worker;}
    @Scheduled(fixedDelayString="${content.import.poll-ms:2000}")
    public void process(){worker.runOnce();}
}
