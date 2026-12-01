package com.laoban.content.application.service;
import com.laoban.content.application.port.in.CurriculumService;
import com.laoban.content.application.port.out.CurriculumRepository;
import com.laoban.content.application.model.ContentPage;
import com.laoban.content.domain.*;
import com.laoban.audit.application.port.in.AuditService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.util.UUID;
@Service
public class CurriculumServiceImpl implements CurriculumService {
    private final CurriculumRepository repository;
    private final AuditService audit;
    public CurriculumServiceImpl(CurriculumRepository repository,AuditService audit){this.repository=repository;this.audit=audit;}
    @Override @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public ContentPage<Curriculum> list(int page,int size){ContentRules.page(page,size);return repository.list(page,size);}
    @Override @Transactional(readOnly=true)
    public Curriculum get(UUID id){return find(id,false);}
    private Curriculum find(UUID id,boolean lock){return repository.find(id,lock).orElseThrow(()->ContentException.missing("Curriculum not found"));}
    @Override @Transactional
    public Curriculum create(UUID actor,Curriculum.Details details){
        audit.requireAdmin(actor);UUID id=UUID.randomUUID();repository.insert(id,details);var result=find(id,false);
        audit.record(actor,"CURRICULUM_CREATED","CURRICULUM",id,null,result,null);return result;
    }
    @Override @Transactional
    public Curriculum update(UUID actor,UUID id,long expected,Curriculum.Details details){
        audit.requireAdmin(actor);var before=find(id,true);ContentRules.version(before.rowVersion(),expected);
        before.editable(repository.hasReleasedHistory(id));repository.update(id,details);var after=find(id,false);
        audit.record(actor,"CURRICULUM_UPDATED","CURRICULUM",id,before,after,null);return after;
    }
    @Override @Transactional
    public void archive(UUID actor,UUID id,long expected){
        audit.requireAdmin(actor);var before=find(id,true);ContentRules.version(before.rowVersion(),expected);
        before.editable(repository.hasReleasedHistory(id));if(before.levelCount()>0)throw ContentException.conflict("Curriculum has levels");
        repository.archive(id);audit.record(actor,"CURRICULUM_ARCHIVED","CURRICULUM",id,before,find(id,false),null);
    }
}
