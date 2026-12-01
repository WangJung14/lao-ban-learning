package com.laoban.ingestion.application.service;
import com.laoban.ingestion.application.port.in.ImportJobService;
import com.laoban.ingestion.application.port.out.ImportRepository;
import com.laoban.ingestion.domain.ImportJob;
import com.laoban.content.application.port.out.DraftRepository;
import com.laoban.content.domain.ContentException;
import com.laoban.audit.application.port.in.AuditService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.UUID;
@Service
public class ImportJobServiceImpl implements ImportJobService {
    private final ImportRepository imports;
    private final DraftRepository drafts;
    private final AuditService audit;
    public ImportJobServiceImpl(ImportRepository imports,DraftRepository drafts,AuditService audit){this.imports=imports;this.drafts=drafts;this.audit=audit;}
    private ImportJob find(UUID id,boolean lock){return imports.find(id,lock).orElseThrow(()->ContentException.missing("Import job not found"));}
    @Override @Transactional
    public ImportJob apply(UUID actor,UUID id){return queue(actor,id,false);}
    @Override @Transactional
    public ImportJob retry(UUID actor,UUID id){return queue(actor,id,true);}
    private ImportJob queue(UUID actor,UUID id,boolean retry){
        audit.requireAdmin(actor);var before=find(id,true);
        if(retry?!before.canRetry():!before.canApply())throw ContentException.conflict("Invalid import job state");
        var draft=drafts.find(before.draftId(),true).orElseThrow(()->ContentException.missing("Managed draft not found"));
        if(draft.rowVersion()!=before.validatedDraftVersion())throw ContentException.conflict("Draft changed since validation; submit a new job");
        imports.queue(id,actor);var result=find(id,false);
        audit.record(actor,retry?"IMPORT_RETRIED":"IMPORT_QUEUED","IMPORT_JOB",id,before,result,null);return result;
    }
    @Override @Transactional
    public ImportJob cancel(UUID actor,UUID id){
        audit.requireAdmin(actor);var before=find(id,true);
        if(!before.canCancel())throw ContentException.conflict("Import job cannot be cancelled");
        imports.cancel(id);var result=find(id,false);
        audit.record(actor,"IMPORT_CANCELLED","IMPORT_JOB",id,before,result,null);return result;
    }
}
