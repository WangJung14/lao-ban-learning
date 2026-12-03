package com.laoban.ingestion.application.service;
import com.laoban.ingestion.application.port.in.ImportService;
import com.laoban.ingestion.application.port.out.*;
import com.laoban.ingestion.domain.ImportJob;
import com.laoban.ingestion.domain.SourceIdentity;
import com.laoban.ingestion.application.model.SourceMapping;
import com.laoban.content.application.port.in.DraftAccessService;
import com.laoban.content.application.model.ContentPage;
import com.laoban.content.domain.*;
import com.laoban.audit.application.port.in.AuditService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.security.*;
import java.util.*;
@Service
public class ImportServiceImpl implements ImportService {
    public static final int MAX_PAYLOAD=5*1024*1024;
    private final ImportRepository imports;
    private final ImportPayloadCodec codec;
    private final DraftAccessService drafts;
    private final AuditService audit;
    public ImportServiceImpl(ImportRepository imports,ImportPayloadCodec codec,DraftAccessService drafts,AuditService audit){this.imports=imports;this.codec=codec;this.drafts=drafts;this.audit=audit;}
    @Override @Transactional
    public ImportJob submit(UUID actor,UUID key,byte[] payload){
        audit.requireAdmin(actor);
        if(payload==null||payload.length==0||payload.length>MAX_PAYLOAD)throw ContentException.invalid("Import payload exceeds limit or is empty");
        String hash=hash(payload);
        var existing=imports.byKey(actor,key);
        if(existing.isPresent())return replay(existing.get(),hash);
        var submission=codec.decode(payload);
        drafts.lockManagedDraft(submission.draftId());
        UUID id=UUID.randomUUID();
        if(!imports.insert(id,actor,key,hash,submission))return replay(imports.byKey(actor,key).orElseThrow(),hash);
        imports.stage(id,submission.rawItems());var job=get(id);
        audit.record(actor,"IMPORT_RECEIVED","IMPORT_JOB",id,null,job,null);return job;
    }
    @Override
    // requireAdmin takes a PostgreSQL row-share lock; this transaction must permit it.
    @Transactional
    public SourceMapping sourceMapping(UUID actor, String sourceName, String sourceId) {
        audit.requireAdmin(actor);
        String name = ContentRules.required(sourceName, 150, "sourceName");
        if (!SourceIdentity.validId(sourceId)) {
            throw ContentException.invalid("Invalid sourceId");
        }
        return imports.sourceMapping(name, sourceId)
            .orElseThrow(() -> ContentException.missing("Source mapping not found"));
    }

    @Override
    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public List<SourceMapping> sourceMappings(UUID actor, UUID job) {
        audit.requireAdmin(actor);
        var existing = get(job);
        if (existing.status() != ImportJob.Status.COMPLETED) {
            throw ContentException.conflict("Import must be completed");
        }
        return imports.sourceMappings(job);
    }

    private ImportJob replay(ImportRepository.Existing existing,String hash){
        if(!existing.payloadHash().equals(hash))throw ContentException.conflict("Idempotency key used for a different payload");
        return existing.job();
    }
    private String hash(byte[] bytes){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    @Override @Transactional(readOnly=true) public ImportJob get(UUID id){return imports.find(id,false).orElseThrow(()->ContentException.missing("Import job not found"));}
    @Override @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public ContentPage<ImportJob> list(int page,int size){ContentRules.page(page,size);return imports.list(page,size);}
}
