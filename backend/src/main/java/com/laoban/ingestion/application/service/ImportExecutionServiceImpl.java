package com.laoban.ingestion.application.service;
import com.laoban.ingestion.application.port.in.ImportExecutionService;
import com.laoban.ingestion.application.port.out.*;
import com.laoban.ingestion.domain.ImportJob;
import com.laoban.content.application.port.in.VocabularyService;
import com.laoban.content.application.port.in.DraftAccessService;
import com.laoban.content.domain.ContentException;
import com.laoban.audit.application.port.in.AuditService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.util.*;
@Service
public class ImportExecutionServiceImpl implements ImportExecutionService {
    private final ImportRepository imports;
    private final DraftAccessService drafts;
    private final ImportRowCodec codec;
    private final VocabularyService vocabulary;
    private final AuditService audit;
    public ImportExecutionServiceImpl(ImportRepository imports,DraftAccessService drafts,ImportRowCodec codec,VocabularyService vocabulary,AuditService audit){
        this.imports=imports;this.drafts=drafts;this.codec=codec;this.vocabulary=vocabulary;this.audit=audit;
    }
    @Override @Transactional(propagation=Propagation.REQUIRES_NEW)
    public Optional<Claim> claim(){
        var job=imports.lockNext();if(job.isEmpty())return Optional.empty();
        UUID claim=UUID.randomUUID();imports.claim(job.get(),claim);return Optional.of(new Claim(job.get(),claim));
    }
    @Override @Transactional(propagation=Propagation.REQUIRES_NEW,timeout=120)
    public void execute(Claim claim){
        // Lock and fence the claim before touching the draft. Crash rolls back the entire batch.
        var locked=imports.lockClaim(claim.jobId(),claim.claimId(),true);
        if(locked.isEmpty())return;
        var before=locked.get();UUID actor=before.applyActorId();
        audit.requireAdmin(actor);
        var draft=drafts.lockManagedDraft(before.draftId());
        if(before.validatedDraftVersion()==null||draft.rowVersion()!=before.validatedDraftVersion()||before.invalidItems()!=0||before.validItems()!=before.totalItems())
            throw ContentException.conflict("Draft or validation changed");
        var rows=imports.items(before.id());
        if(rows.size()!=before.totalItems())throw ContentException.conflict("Staged item count changed");
        for(var staged:rows){
            var row=codec.decode(staged.raw());
            if (row.sourceId() != null
                    && imports.sourceMapping(before.sourceName(), row.sourceId()).isPresent()) {
                throw ContentException.conflict("Source identity already mapped");
            }
            var created = vocabulary.create(actor, before.draftId(), row.content(), row.topicIds());
            if (row.sourceId() != null && !imports.insertSourceMapping(
                    before.sourceName(), row.sourceId(), created.id(), created.revisionNo(),
                    before.id(), staged.row())) {
                // A concurrent import may have won after validation. Roll back the entire batch.
                throw ContentException.conflict("Source identity already mapped");
            }
        }
        imports.complete(before.id());
        audit.record(actor,"IMPORT_COMPLETED","IMPORT_JOB",before.id(),before,imports.find(before.id(),false).orElseThrow(),null);
    }
    @Override @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void fail(Claim claim,String reason){
        var job=imports.lockClaim(claim.jobId(),claim.claimId(),false);
        if(job.isEmpty())return;
        markFailed(job.get(),reason);
    }
    @Override @Transactional(propagation=Propagation.REQUIRES_NEW)
    public boolean expireExhausted(){
        var id=imports.lockExhausted();if(id.isEmpty())return false;
        markFailed(imports.find(id.get(),false).orElseThrow(),"LEASE_ATTEMPTS_EXHAUSTED");return true;
    }
    private void markFailed(ImportJob before,String reason){
        imports.fail(before.id(),reason);
        audit.record(before.applyActorId(),"IMPORT_FAILED","IMPORT_JOB",before.id(),before,imports.find(before.id(),false).orElseThrow(),reason);
    }
}
