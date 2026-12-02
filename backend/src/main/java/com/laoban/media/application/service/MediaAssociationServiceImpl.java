package com.laoban.media.application.service;

import com.laoban.audit.application.port.in.AuditService;
import com.laoban.content.application.port.out.*;
import com.laoban.content.domain.ContentRules;
import com.laoban.media.application.model.*;
import com.laoban.media.application.model.MediaRecords.*;
import com.laoban.media.application.model.RevisionMediaView.*;
import com.laoban.media.application.port.in.MediaAssociationService;
import com.laoban.media.application.port.out.MediaRepository;
import com.laoban.media.domain.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import java.util.*;

@Service
@Profile("local | test")
@ConditionalOnProperty(name={"identity.enabled","media.storage.enabled"},havingValue="true")
public class MediaAssociationServiceImpl implements MediaAssociationService {
    private final MediaRepository media;
    private final WordRepository words;
    private final CharacterRepository characters;
    private final DraftRepository drafts;
    private final AuditService audit;
    public MediaAssociationServiceImpl(MediaRepository media,WordRepository words,CharacterRepository characters,DraftRepository drafts,AuditService audit){
        this.media=media;this.words=words;this.characters=characters;this.drafts=drafts;this.audit=audit;
    }
    private static MediaException invalid(String m){return new MediaException(MediaException.Kind.INVALID,m);}
    private static MediaException conflict(String m){return new MediaException(MediaException.Kind.CONFLICT,m);}
    private static MediaException missing(String m){return new MediaException(MediaException.Kind.NOT_FOUND,m);}
    private static void size(List<?> items,int limit){
        if(items==null||items.size()>limit||items.stream().anyMatch(Objects::isNull))throw invalid("Invalid media items");
    }
    private static void text(String value,int limit){
        if(value==null||value.isBlank()||value.length()>limit||value.codePoints().anyMatch(Character::isISOControl))throw invalid("Invalid media text");
    }
    private static void audioRules(List<Audio> items,Set<String> readings,boolean word){
        size(items,100);Set<String> keys=new HashSet<>(),defaults=new HashSet<>();
        for(var a:items){
            text(a.reading(),word?300:100);text(a.locale(),35);
            if(a.assetId()==null||!readings.contains(a.reading())||!a.locale().matches("[A-Za-z]{2,8}(-[A-Za-z0-9]{1,8})*"))
                throw invalid("Invalid audio reading or locale");
            if(!keys.add(a.assetId()+":"+a.reading())||(a.isDefault()&&!defaults.add(word?"WORD":a.reading())))
                throw invalid("Duplicate audio or default");
        }
    }
    private static void imageRules(List<Image> items){
        size(items,100);Set<UUID> ids=new HashSet<>();Set<Integer> positions=new HashSet<>();
        for(var i:items)if(i.assetId()==null||i.position()<0||!ids.add(i.assetId())||!positions.add(i.position())
            ||(i.altText()!=null&&(i.altText().length()>500||i.altText().codePoints().anyMatch(Character::isISOControl))))
            throw invalid("Invalid image or duplicate position");
    }
    private Map<UUID,AssetRow> lockAssets(Collection<UUID> ids){
        Map<UUID,AssetRow> rows=new HashMap<>();
        for(UUID id:ids.stream().distinct().sorted().toList())media.asset(id,true).ifPresent(a->rows.put(id,a));
        return rows;
    }
    private static boolean eligible(Map<UUID,AssetRow> rows,UUID id,MediaType type){
        var row=rows.get(id);return row!=null&&row.state().linkable()&&MediaType.of(row.object().object().key().format())==type;
    }
    private static void require(Map<UUID,AssetRow> rows,UUID id,MediaType type){
        if(!eligible(rows,id,type))throw conflict("Media asset is missing, incompatible or not approved for linking");
    }
    private static RevisionMediaView wordView(UUID id,int rev,List<WordLink> links){
        return new RevisionMediaView(id,rev,links.stream().filter(l->l.mediaType()==MediaType.AUDIO)
            .map(l->new Audio(l.assetId(),l.reading(),l.locale(),l.isDefault())).toList(),
            links.stream().filter(l->l.mediaType()==MediaType.IMAGE).map(l->new Image(l.assetId(),l.position(),l.altText())).toList(),List.of());
    }
    private static RevisionMediaView characterView(UUID id,int rev,List<CharacterLink> links){
        return new RevisionMediaView(id,rev,links.stream().filter(l->l.mediaType()==MediaType.AUDIO)
            .map(l->new Audio(l.assetId(),l.reading(),l.locale(),l.isDefault())).toList(),List.of(),
            links.stream().filter(l->l.mediaType()==MediaType.STROKE_DATA).map(l->new Stroke(l.assetId(),l.strokeVersion())).toList());
    }
    @Override
    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public RevisionMediaView readWord(UUID actor, UUID draft, UUID word, Integer revisionNo) {
        audit.requireAdmin(actor);
        drafts.find(draft, false).orElseThrow(() -> missing("Managed draft not found"));
        int current = words.currentRevision(draft, word).orElseThrow(() -> missing("Word not in draft"));
        int revision = revisionNo == null ? current : revisionNo;
        if (revision < 1) {
            throw invalid("Revision number must be positive");
        }
        words.revision(word, revision).orElseThrow(() -> missing("Word revision not found"));
        return wordView(word, revision, media.wordLinks(word, revision));
    }

    @Override
    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public RevisionMediaView readCharacter(UUID actor, UUID character, Integer revisionNo) {
        audit.requireAdmin(actor);
        if (revisionNo != null && revisionNo < 1) {
            throw invalid("Revision number must be positive");
        }
        var row = (revisionNo == null ? characters.latest(character, false) : characters.revision(character, revisionNo))
            .orElseThrow(() -> missing("Character revision not found"));
        return characterView(character, row.revisionNo(), media.characterLinks(character, row.revisionNo()));
    }

    @Override @Transactional
    public RevisionMediaView wordAudio(UUID actor,UUID draft,UUID word,int expected,List<Audio> items){
        return word(actor,draft,word,expected,MediaType.AUDIO,items,List.of());
    }
    @Override @Transactional
    public RevisionMediaView wordImages(UUID actor,UUID draft,UUID word,int expected,List<Image> items){
        return word(actor,draft,word,expected,MediaType.IMAGE,List.of(),items);
    }
    private RevisionMediaView word(UUID actor,UUID draft,UUID word,int expected,MediaType slot,List<Audio> audio,List<Image> images){
        audit.requireAdmin(actor);
        drafts.find(draft,true).orElseThrow(()->missing("Managed draft not found"));
        var before=words.find(draft,word).orElseThrow(()->missing("Word not in draft"));
        ContentRules.version(before.revisionNo(),expected);
        audioRules(audio,Set.of(before.pinyin()),true);imageRules(images);
        var old=media.wordLinks(word,expected);
        int next=words.append(word,before.content(),actor);
        var ids=new ArrayList<UUID>();old.forEach(l->ids.add(l.assetId()));audio.forEach(l->ids.add(l.assetId()));images.forEach(l->ids.add(l.assetId()));
        var assets=lockAssets(ids);
        audio.forEach(l->require(assets,l.assetId(),MediaType.AUDIO));images.forEach(l->require(assets,l.assetId(),MediaType.IMAGE));
        for(var l:old)if(l.mediaType()!=slot&&eligible(assets,l.assetId(),l.mediaType()))
            media.insertWordLink(new WordLink(UUID.randomUUID(),word,next,l.assetId(),l.mediaType(),l.reading(),l.locale(),l.isDefault(),l.position(),l.altText()));
        for(var l:audio)media.insertWordLink(new WordLink(UUID.randomUUID(),word,next,l.assetId(),MediaType.AUDIO,l.reading(),l.locale(),l.isDefault(),null,null));
        for(var l:images)media.insertWordLink(new WordLink(UUID.randomUUID(),word,next,l.assetId(),MediaType.IMAGE,null,null,false,l.position(),l.altText()));
        words.insertCharacterLinks(word,next,before.characters());words.attach(draft,word,next);drafts.bump(draft);
        var result=wordView(word,next,media.wordLinks(word,next));
        audit.record(actor,"WORD_MEDIA_REPLACED","WORD",word,wordView(word,expected,old),result,slot.name());
        return result;
    }
    @Override @Transactional
    public RevisionMediaView characterAudio(UUID actor,UUID id,int expected,List<Audio> items){
        return character(actor,id,expected,MediaType.AUDIO,items,List.of());
    }
    @Override @Transactional
    public RevisionMediaView characterStroke(UUID actor,UUID id,int expected,List<Stroke> items){
        return character(actor,id,expected,MediaType.STROKE_DATA,List.of(),items);
    }
    private RevisionMediaView character(UUID actor,UUID id,int expected,MediaType slot,List<Audio> audio,List<Stroke> stroke){
        audit.requireAdmin(actor);var before=characters.latest(id,true).orElseThrow(()->missing("Character not found"));
        ContentRules.version(before.revisionNo(),expected);
        audioRules(audio,before.readings().stream().map(r->r.pinyin()).collect(java.util.stream.Collectors.toSet()),false);
        size(stroke,1);for(var s:stroke){if(s.assetId()==null)throw invalid("Stroke asset required");text(s.strokeVersion(),100);}
        var old=media.characterLinks(id,expected);
        var ids=new ArrayList<UUID>();old.forEach(l->ids.add(l.assetId()));audio.forEach(l->ids.add(l.assetId()));stroke.forEach(l->ids.add(l.assetId()));
        var assets=lockAssets(ids);audio.forEach(l->require(assets,l.assetId(),MediaType.AUDIO));stroke.forEach(l->require(assets,l.assetId(),MediaType.STROKE_DATA));
        int next=expected+1;characters.append(id,next,before.content(),actor);
        for(var l:old)if(l.mediaType()!=slot&&eligible(assets,l.assetId(),l.mediaType()))
            media.insertCharacterLink(new CharacterLink(UUID.randomUUID(),id,next,l.assetId(),l.mediaType(),l.reading(),l.locale(),l.isDefault(),l.strokeVersion()));
        for(var l:audio)media.insertCharacterLink(new CharacterLink(UUID.randomUUID(),id,next,l.assetId(),MediaType.AUDIO,l.reading(),l.locale(),l.isDefault(),null));
        for(var l:stroke)media.insertCharacterLink(new CharacterLink(UUID.randomUUID(),id,next,l.assetId(),MediaType.STROKE_DATA,null,null,false,l.strokeVersion()));
        var result=characterView(id,next,media.characterLinks(id,next));
        audit.record(actor,"CHARACTER_MEDIA_REPLACED","CHARACTER",id,characterView(id,expected,old),result,slot.name());
        return result;
    }
    @Override @Transactional(isolation=Isolation.REPEATABLE_READ)
    public MediaCoverage coverage(UUID actor,UUID level,UUID draft){
        audit.requireAdmin(actor);var target=drafts.find(draft,false).orElseThrow(()->missing("Managed draft not found"));
        if(!target.id().equals(level))throw missing("Draft does not belong to level");
        return media.coverage(level,draft);
    }
}
