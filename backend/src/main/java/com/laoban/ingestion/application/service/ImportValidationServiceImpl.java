package com.laoban.ingestion.application.service;
import com.laoban.ingestion.application.port.in.ImportValidationService;
import com.laoban.ingestion.application.port.out.*;
import com.laoban.ingestion.application.model.ImportRowReport;
import com.laoban.ingestion.domain.*;
import com.laoban.content.application.port.in.VocabularyService;
import com.laoban.content.application.port.in.DraftAccessService;
import com.laoban.content.application.model.ContentPage;
import com.laoban.content.domain.*;
import com.laoban.audit.application.port.in.AuditService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.util.*;
@Service
public class ImportValidationServiceImpl implements ImportValidationService {
    private final ImportRepository imports;
    private final DraftAccessService drafts;
    private final ImportRowCodec codec;
    private final VocabularyService vocabulary;
    private final AuditService audit;
    public ImportValidationServiceImpl(ImportRepository imports,DraftAccessService drafts,ImportRowCodec codec,VocabularyService vocabulary,AuditService audit){
        this.imports=imports;this.drafts=drafts;this.codec=codec;this.vocabulary=vocabulary;this.audit=audit;
    }
    private ImportJob find(UUID id,boolean lock){return imports.find(id,lock).orElseThrow(()->ContentException.missing("Import job not found"));}
    @Override @Transactional
    public ImportJob validate(UUID actor,UUID id){
        audit.requireAdmin(actor);var before=find(id,true);
        if(before.status()!=ImportJob.Status.RECEIVED)throw ContentException.conflict("Only received jobs may be validated");
        var draft=drafts.lockManagedDraft(before.draftId());
        Set<WordContent.DuplicateKey> keys=new HashSet<>();Set<String> hanziSeen=new HashSet<>();
        Set<String> sourceIds = new HashSet<>();
        int valid=0,invalid=0,warning=0;
        for(var staged:imports.items(id)){
            List<ImportDiagnostic> errors=new ArrayList<>(),warnings=new ArrayList<>();
            try{
                var row=codec.decode(staged.raw());
                if (row.sourceId() != null) {
                    if (!sourceIds.add(row.sourceId())) {
                        errors.add(new ImportDiagnostic("sourceId", "DUPLICATE_SOURCE_ID",
                            "Source ID occurs more than once in this batch"));
                    } else if (imports.sourceMapping(before.sourceName(), row.sourceId()).isPresent()) {
                        errors.add(new ImportDiagnostic("sourceId", "SOURCE_ID_EXISTS",
                            "Source identity is already mapped; CREATE_ONLY cannot replace it"));
                    }
                }
                if(!keys.add(row.content().duplicateKey()))errors.add(new ImportDiagnostic("item","DUPLICATE_IN_BATCH","Exact duplicate in batch"));
                else{
                    var check=vocabulary.checkCreate(before.draftId(),row.content(),row.topicIds());
                    if(check.errorCode()!=null)errors.add(new ImportDiagnostic("item",check.errorCode(),check.errorMessage()));
                    else if(check.possibleDuplicate()||!hanziSeen.add(row.content().hanzi()))warnings.add(new ImportDiagnostic("hanzi","POSSIBLE_DUPLICATE","Same Hanzi with different reading or meaning; review manually"));
                }
            }catch(ImportRowException e){errors.add(e.diagnostic());}
            if(errors.isEmpty())valid++;else invalid++;
            if(!warnings.isEmpty())warning++;
            imports.storeDiagnostics(id,new ImportRowReport(staged.row(),errors,warnings));
        }
        imports.finishValidation(id,draft.rowVersion(),valid,invalid,warning);
        var after=find(id,false);audit.record(actor,"IMPORT_VALIDATED","IMPORT_JOB",id,before,after,null);return after;
    }
    @Override @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public ContentPage<ImportRowReport> diagnostics(UUID id,int page,int size){ContentRules.page(page,size);find(id,false);return imports.diagnostics(id,page,size);}
}
