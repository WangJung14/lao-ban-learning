package com.laoban.content.application.service;
import com.laoban.audit.application.port.in.AuditService;
import com.laoban.content.application.port.in.CharacterService;
import com.laoban.content.application.port.out.*;
import com.laoban.content.application.model.*;
import com.laoban.content.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.util.*;
@Service
public class CharacterServiceImpl implements CharacterService {
    private final CharacterRepository characters;
    private final WordRepository words;
    private final DraftRepository drafts;
    private final AuditService audit;
    private final com.laoban.content.application.port.out.RevisionMediaInheritance media;
    public CharacterServiceImpl(CharacterRepository characters,WordRepository words,DraftRepository drafts,AuditService audit,com.laoban.content.application.port.out.RevisionMediaInheritance media){
        this.characters=characters;this.words=words;this.drafts=drafts;this.audit=audit;this.media=media;
    }
    private CharacterRevision find(UUID id,boolean lock){return characters.latest(id,lock).orElseThrow(()->ContentException.missing("Character not found"));}
    @Override @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public ContentPage<CharacterRevision> list(int page,int size){ContentRules.page(page,size);return characters.list(page,size);}
    @Override @Transactional(readOnly=true)
    public CharacterRevision get(UUID id){return find(id,false);}
    @Override @Transactional
    public CharacterRevision create(UUID actor,String hanzi,CharacterContent content){
        audit.requireAdmin(actor);UUID id=UUID.randomUUID();characters.insert(id,CharacterContent.singleHan(hanzi));characters.append(id,1,content,actor);
        var result=find(id,false);audit.record(actor,"CHARACTER_CREATED","CHARACTER",id,null,result,null);return result;
    }
    @Override @Transactional
    public CharacterRevision update(UUID actor,UUID id,int expected,CharacterContent content){
        audit.requireAdmin(actor);var before=find(id,true);ContentRules.version(before.revisionNo(),expected);
        characters.append(id,expected+1,content,actor);
        media.copyCharacter(id,expected,expected+1,content.readings().stream().map(CharacterContent.Reading::pinyin).collect(java.util.stream.Collectors.toSet()),
            Objects.equals(before.traditional(),content.traditional())&&Objects.equals(before.strokeCount(),content.strokeCount()));
        var result=find(id,false);
        audit.record(actor,"CHARACTER_UPDATED","CHARACTER",id,before,result,null);return result;
    }
    @Override @Transactional
    public WordDraft link(UUID actor,UUID draft,UUID word,int expected,List<Link> links){
        audit.requireAdmin(actor);drafts.find(draft,true).orElseThrow(()->ContentException.missing("Managed draft not found"));
        var before=words.find(draft,word).orElseThrow(()->ContentException.missing("Word not in draft"));ContentRules.version(before.revisionNo(),expected);
        int[] codepoints=before.hanzi().codePoints().toArray();
        if(links==null||links.size()>100||links.stream().anyMatch(Objects::isNull))throw ContentException.invalid("Invalid character links");
        var seen=new HashSet<Integer>();var resolved=new ArrayList<WordCharacterLink>();
        for(var link:links){
            int position=link.position();
            if(position<0||position>=codepoints.length||!seen.add(position))throw ContentException.invalid("Invalid character position");
            var character=find(link.characterId(),false);
            if(character.hanzi().codePointAt(0)!=codepoints[position])throw ContentException.conflict("Character does not match word position");
            String reading=ContentRules.required(link.reading(),100,"reading");
            if(character.readings().stream().noneMatch(r->r.pinyin().equalsIgnoreCase(reading)))throw ContentException.conflict("Reading not in character revision");
            resolved.add(new WordCharacterLink(character.id(),character.revisionNo(),position,reading));
        }
        long count=Arrays.stream(codepoints).filter(cp->Character.UnicodeScript.of(cp)==Character.UnicodeScript.HAN).count();
        if(resolved.size()!=count)throw ContentException.invalid("Provide every Han character position");
        int revision=words.append(word,before.content(),actor);words.insertCharacterLinks(word,revision,resolved);media.copyWord(word,before.revisionNo(),revision);
        words.attach(draft,word,revision);drafts.bump(draft);
        var result=words.find(draft,word).orElseThrow();audit.record(actor,"WORD_CHARACTERS_LINKED","WORD",word,before,result,null);return result;
    }
}
