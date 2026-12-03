package com.laoban.ingestion.application.service;
import com.laoban.ingestion.application.port.in.ImportWorker;
import com.laoban.ingestion.application.port.in.ImportExecutionService;
import com.laoban.content.domain.ContentException;
import org.springframework.stereotype.Service;
import org.slf4j.LoggerFactory;
@Service
public class ImportWorkerImpl implements ImportWorker {
    private final ImportExecutionService execution;
    public ImportWorkerImpl(ImportExecutionService execution){this.execution=execution;}
    @Override public boolean runOnce(){
        if(execution.expireExhausted())return true;
        var claim=execution.claim();if(claim.isEmpty())return false;
        try{execution.execute(claim.get());}
        catch(RuntimeException failure){
            String reason=failure instanceof ContentException e?"IMPORT_"+e.kind().name():"IMPORT_EXECUTION_FAILED";
            LoggerFactory.getLogger(ImportWorkerImpl.class).warn("Import job {} failed with {}",claim.get().jobId(),reason);
            execution.fail(claim.get(),reason);
        }
        return true;
    }
}
