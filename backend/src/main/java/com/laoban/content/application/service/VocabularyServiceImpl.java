package com.laoban.content.application.service;
import com.laoban.audit.application.port.in.AuditService;
import com.laoban.content.application.port.in.VocabularyService;
import com.laoban.content.application.port.out.*;
import com.laoban.content.application.model.*;
import com.laoban.content.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.util.*;
@Service
public class VocabularyServiceImpl implements VocabularyService {
    private final WordRepository words;
    private final DraftRepository drafts;
    private final TopicRepository topics;
    private final AuditService audit;
    private final com.laoban.content.application.port.out.RevisionMediaInheritance media;
    public VocabularyServiceImpl(WordRepository words,DraftRepository drafts,TopicRepository topics,AuditService audit,com.laoban.content.application.port.out.RevisionMediaInheritance media){
        this.words=words;this.drafts=drafts;this.topics=topics;this.audit=audit;this.media=media;
    }
    private LevelDraft draft(UUID id,boolean lock){return drafts.find(id,lock).orElseThrow(()->ContentException.missing("Managed draft not found"));}
    private WordDraft find(UUID draft,UUID word){return words.find(draft,word).orElseThrow(()->ContentException.missing("Word not in draft"));}
    private List<UUID> validateTopics(UUID draft,List<UUID> ids){
        if(ids==null)return List.of();
        if(ids.size()>50||ids.stream().anyMatch(Objects::isNull)||new HashSet<>(ids).size()!=ids.size())throw ContentException.invalid("Invalid topic IDs");
        for(UUID id:ids)if(topics.find(draft,id).filter(t->!t.archived()).isEmpty())throw ContentException.conflict("Topic not active in target draft");
        return List.copyOf(ids);
    }
    @Override @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public ContentPage<WordDraft> list(UUID draft,int page,int size){ContentRules.page(page,size);draft(draft,false);return words.list(draft,page,size);}
    @Override @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public WordDraft get(UUID draft,UUID id){draft(draft,false);return find(draft,id);}
    @Override @Transactional(readOnly=true)
    public CreateCheck checkCreate(UUID draft,WordContent content,List<UUID> topicIds){
        try{draft(draft,false);validateTopics(draft,topicIds);}
        catch(ContentException e){return new CreateCheck("INVALID_DRAFT_OR_TOPICS",e.getMessage(),false);}
        if(words.duplicate(draft,content,null))return new CreateCheck("EXACT_DUPLICATE","Exact vocabulary duplicate in draft",false);
        return new CreateCheck(null,null,words.similar(draft,content.hanzi()));
    }
    @Override @Transactional
    public WordDraft create(UUID actor,UUID draft,WordContent content,List<UUID> topicIds){
        audit.requireAdmin(actor);var level=draft(draft,true);var ids=validateTopics(draft,topicIds);
        if(words.duplicate(draft,content,null))throw ContentException.conflict("Exact vocabulary duplicate in draft");
        UUID id=UUID.randomUUID();words.createWord(id);return save(actor,level,id,content,ids,null);
    }
    @Override @Transactional
    public WordDraft update(UUID actor,UUID draft,UUID id,int expected,WordContent content,List<UUID> topicIds){
        audit.requireAdmin(actor);var level=draft(draft,true);var before=find(draft,id);ContentRules.version(before.revisionNo(),expected);
        var ids=validateTopics(draft,topicIds);if(words.duplicate(draft,content,id))throw ContentException.conflict("Exact vocabulary duplicate in draft");
        return save(actor,level,id,content,ids,before);
    }
    private WordDraft save(UUID actor,LevelDraft level,UUID id,WordContent content,List<UUID> ids,WordDraft before){
        UUID draft=level.draftId();int revision=words.append(id,content,actor);
        if(before!=null&&before.hanzi().equals(content.hanzi())&&before.pinyin().equals(content.pinyin())){
            words.insertCharacterLinks(id,revision,before.characters());
            if(Objects.equals(before.traditional(),content.traditional()))media.copyWord(id,before.revisionNo(),revision);
        }
        words.attach(draft,id,revision);
        words.replaceTopics(draft,level.id(),id,ids);drafts.bump(draft);var after=find(draft,id);
        audit.record(actor,before==null?"WORD_CREATED":"WORD_UPDATED","WORD",id,before,after,null);return after;
    }
    @Override @Transactional
    public void remove(UUID actor,UUID draft,UUID id,int expected){
        audit.requireAdmin(actor);draft(draft,true);var before=find(draft,id);ContentRules.version(before.revisionNo(),expected);
        words.remove(draft,id);drafts.bump(draft);audit.record(actor,"WORD_REMOVED_FROM_DRAFT","WORD",id,before,null,null);
    }
}
