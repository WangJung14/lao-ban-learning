package com.laoban.content.application.service;
import com.laoban.audit.application.port.in.AuditService;
import com.laoban.content.application.port.in.TopicService;
import com.laoban.content.application.port.out.*;
import com.laoban.content.application.model.ContentPage;
import com.laoban.content.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.util.UUID;
@Service
public class TopicServiceImpl implements TopicService {
    private final TopicRepository topics;
    private final DraftRepository drafts;
    private final AuditService audit;
    public TopicServiceImpl(TopicRepository topics,DraftRepository drafts,AuditService audit){this.topics=topics;this.drafts=drafts;this.audit=audit;}
    private LevelDraft draft(UUID id,boolean lock){return drafts.find(id,lock).orElseThrow(()->ContentException.missing("Managed draft not found"));}
    private TopicDraft find(UUID draft,UUID id){return topics.find(draft,id).orElseThrow(()->ContentException.missing("Topic not found in draft"));}
    @Override @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public ContentPage<TopicDraft> list(UUID level,UUID draft,int page,int size){ContentRules.page(page,size);if(!draft(draft,false).id().equals(level))throw ContentException.conflict("Draft belongs to another level");return topics.list(draft,page,size);}
    @Override @Transactional(readOnly=true)
    public TopicDraft get(UUID draft,UUID id){draft(draft,false);return find(draft,id);}
    @Override @Transactional
    public TopicDraft create(UUID actor,UUID level,UUID draft,TopicDraft.Details details){
        audit.requireAdmin(actor);if(!draft(draft,true).id().equals(level))throw ContentException.conflict("Draft belongs to another level");
        UUID id=UUID.randomUUID();topics.insert(id,level,draft,details);drafts.bump(draft);var after=find(draft,id);
        audit.record(actor,"TOPIC_CREATED","TOPIC",id,null,after,null);return after;
    }
    @Override @Transactional
    public TopicDraft update(UUID actor,UUID draft,UUID id,long expected,TopicDraft.Details details){
        audit.requireAdmin(actor);draft(draft,true);var before=find(draft,id);ContentRules.version(before.rowVersion(),expected);
        if(before.archived())throw ContentException.conflict("Topic archived");
        topics.update(draft,id,details);drafts.bump(draft);var after=find(draft,id);
        audit.record(actor,"TOPIC_UPDATED","TOPIC",id,before,after,null);return after;
    }
    @Override @Transactional
    public void archive(UUID actor,UUID draft,UUID id,long expected){
        audit.requireAdmin(actor);draft(draft,true);var before=find(draft,id);ContentRules.version(before.rowVersion(),expected);
        if(before.archived()||before.wordCount()>0)throw ContentException.conflict("Topic archived or still has words");
        topics.archive(draft,id);drafts.bump(draft);audit.record(actor,"TOPIC_ARCHIVED","TOPIC",id,before,find(draft,id),null);
    }
}
