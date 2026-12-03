package com.laoban.content.application.service;
import com.laoban.audit.application.port.in.AuditService;
import com.laoban.content.application.port.in.RevisionService;
import com.laoban.content.application.port.out.*;
import com.laoban.content.application.model.*;
import com.laoban.content.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.util.*;
@Service
public class RevisionServiceImpl implements RevisionService {
    private final WordRepository words;
    private final DraftRepository drafts;
    private final AuditService audit;
    private final com.laoban.content.application.port.out.RevisionMediaInheritance media;
    public RevisionServiceImpl(WordRepository words,DraftRepository drafts,AuditService audit,com.laoban.content.application.port.out.RevisionMediaInheritance media){this.words=words;this.drafts=drafts;this.audit=audit;this.media=media;}
    private WordRevision find(UUID word,int revision){return words.revision(word,revision).orElseThrow(()->ContentException.missing("Revision not found"));}
    private int current(UUID draft,UUID word){
        if(draft==null)return -1;
        drafts.find(draft,false).orElseThrow(()->ContentException.missing("Managed draft not found"));
        return words.currentRevision(draft,word).orElse(-1);
    }
    private RevisionView view(WordRevision revision,int current){
        return new RevisionView(revision,words.characterLinks(revision.wordId(),revision.revisionNo()),words.published(revision.wordId(),revision.revisionNo()),revision.revisionNo()==current);
    }
    @Override @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public ContentPage<RevisionView> history(UUID word,UUID draft,int page,int size){
        ContentRules.page(page,size);if(!words.exists(word))throw ContentException.missing("Word not found");
        int current=current(draft,word);var result=words.history(word,page,size);
        var revisionNumbers=result.items().stream().map(WordRevision::revisionNo).toList();
        var links=words.characterLinks(word,revisionNumbers);var published=words.publishedRevisions(word,revisionNumbers);
        return ContentPage.of(result.items().stream().map(r->new RevisionView(r,links.getOrDefault(r.revisionNo(),List.of()),
            published.contains(r.revisionNo()),r.revisionNo()==current)).toList(),page,size,result.totalElements());
    }
    @Override @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public RevisionView get(UUID word,int revision,UUID draft){return view(find(word,revision),current(draft,word));}
    @Override @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Comparison compare(UUID word,int from,int to){
        var a=find(word,from).content();var b=find(word,to).content();Map<String,Change> changes=new LinkedHashMap<>();
        diff(changes,"hanzi",a.hanzi(),b.hanzi());diff(changes,"traditional",a.traditional(),b.traditional());diff(changes,"pinyin",a.pinyin(),b.pinyin());
        diff(changes,"meaningVi",a.meaningVi(),b.meaningVi());diff(changes,"meaningEn",a.meaningEn(),b.meaningEn());diff(changes,"partOfSpeech",a.partOfSpeech(),b.partOfSpeech());
        diff(changes,"examples",a.examples(),b.examples());diff(changes,"notes",a.notes(),b.notes());diff(changes,"characters",words.characterLinks(word,from),words.characterLinks(word,to));
        return new Comparison(word,from,to,changes);
    }
    private void diff(Map<String,Change> changes,String field,Object before,Object after){if(!Objects.equals(before,after))changes.put(field,new Change(before,after));}
    @Override @Transactional
    public WordDraft restore(UUID actor,UUID draft,UUID word,int revision,int expected,String rawReason){
        audit.requireAdmin(actor);String reason=ContentRules.required(rawReason,500,"reason");
        drafts.find(draft,true).orElseThrow(()->ContentException.missing("Managed draft not found"));
        var before=words.find(draft,word).orElseThrow(()->ContentException.missing("Word not in draft"));ContentRules.version(before.revisionNo(),expected);
        var source=find(word,revision);if(words.duplicate(draft,source.content(),word))throw ContentException.conflict("Duplicate vocabulary in draft");
        int next=words.append(word,source.content(),actor);words.insertCharacterLinks(word,next,words.characterLinks(word,revision));media.copyWord(word,revision,next);words.attach(draft,word,next);drafts.bump(draft);
        var result=words.find(draft,word).orElseThrow();audit.record(actor,"WORD_REVISION_RESTORED","WORD",word,before,result,reason);return result;
    }
}
