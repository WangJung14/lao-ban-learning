package com.laoban.media.application.service;

import com.laoban.audit.application.port.in.AuditService;
import com.laoban.content.application.port.in.RevisionAssembly;
import com.laoban.media.application.model.*;
import com.laoban.media.application.model.MediaRecords.*;
import com.laoban.media.application.model.RevisionMediaView.*;
import com.laoban.media.application.port.in.MediaAssociationService;
import com.laoban.media.application.port.out.MediaRepository;
import com.laoban.media.application.port.out.MediaStorage;
import com.laoban.media.application.port.out.MediaUploadCodec;
import com.laoban.media.application.port.out.MediaProvenanceReader;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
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
    private final RevisionAssembly content;
    private final AuditService audit;

    private final MediaStorage storage;
    private final MediaUploadCodec codec;
    private final MediaProvenanceReader provenance;

    public MediaAssociationServiceImpl(MediaRepository media, RevisionAssembly content, AuditService audit,
            MediaStorage storage, MediaUploadCodec codec, MediaProvenanceReader provenance) {
        this.media = media;
        this.content = content;
        this.audit = audit;
        this.storage = storage;
        this.codec = codec;
        this.provenance = provenance;
    }

    private void validateStroke(AssetRow asset, Stroke stroke, RevisionAssembly.StrokeTarget target) {
        Map<String, Object> evidence = provenance.read(asset.declaration().provenanceJson());
        if (!target.hanzi().equals(evidence.get("hanzi"))
                || !stroke.strokeVersion().equals(evidence.get("sourceVersion"))) {
            throw conflict("Stroke provenance does not match character or source version");
        }
        if (target.strokeCount() == null) {
            throw conflict("Character stroke count must be known before linking");
        }
        var object = asset.object().object();
        try (var input = storage.open(object.key())) {
            byte[] bytes = input.readNBytes((int) object.sizeBytes() + 1);
            String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            if (bytes.length != object.sizeBytes() || !digest.equals(object.key().sha256())) {
                throw new IOException("Stored stroke integrity mismatch");
            }
            if (codec.strokeCount(bytes) != target.strokeCount()) {
                throw conflict("Stroke count does not match character revision");
            }
        } catch (IOException | NoSuchAlgorithmException failure) {
            throw new MediaException(MediaException.Kind.UNAVAILABLE, "Stroke bytes unavailable or corrupt");
        }
    }

    private static MediaException invalid(String m){return new MediaException(MediaException.Kind.INVALID,m);}
    private static MediaException conflict(String m){return new MediaException(MediaException.Kind.CONFLICT,m);}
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
            ||(i.altText()!=null&&(i.altText().isBlank()||!i.altText().equals(i.altText().strip())||i.altText().length()>500||i.altText().codePoints().anyMatch(Character::isISOControl))))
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
        int revision = content.wordRevision(draft, word, revisionNo);
        return wordView(word, revision, media.wordLinks(word, revision));
    }

    @Override
    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public RevisionMediaView readCharacter(UUID actor, UUID character, Integer revisionNo) {
        audit.requireAdmin(actor);
        int revision = content.characterRevision(character, revisionNo);
        return characterView(character, revision, media.characterLinks(character, revision));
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
        var old = media.wordLinks(word, expected);
        int next = content.reviseWord(actor, draft, word, expected, (revision, pinyin) -> {
            audioRules(audio, Set.of(pinyin), true);
            imageRules(images);
            var ids = new ArrayList<UUID>();
            old.forEach(l -> ids.add(l.assetId()));
            audio.forEach(l -> ids.add(l.assetId()));
            images.forEach(l -> ids.add(l.assetId()));
            var assets = lockAssets(ids);
            audio.forEach(l -> require(assets, l.assetId(), MediaType.AUDIO));
            images.forEach(l -> require(assets, l.assetId(), MediaType.IMAGE));
            for (var l : old) {
                if (l.mediaType() != slot && eligible(assets, l.assetId(), l.mediaType())) {
                    media.insertWordLink(new WordLink(UUID.randomUUID(), word, revision, l.assetId(),
                        l.mediaType(), l.reading(), l.locale(), l.isDefault(), l.position(), l.altText()));
                }
            }
            for (var l : audio) {
                media.insertWordLink(new WordLink(UUID.randomUUID(), word, revision, l.assetId(),
                    MediaType.AUDIO, l.reading(), l.locale(), l.isDefault(), null, null));
            }
            for (var l : images) {
                media.insertWordLink(new WordLink(UUID.randomUUID(), word, revision, l.assetId(),
                    MediaType.IMAGE, null, null, false, l.position(), l.altText()));
            }
        });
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
        audit.requireAdmin(actor);
        var old = media.characterLinks(id, expected);
        int next = content.reviseCharacter(actor, id, expected, (revision, readings) -> {
            audioRules(audio, readings, false);
            size(stroke, 1);
            for (var s : stroke) {
                if (s.assetId() == null) {
                    throw invalid("Stroke asset required");
                }
                text(s.strokeVersion(), 100);
                if (!s.strokeVersion().equals(s.strokeVersion().strip())) {
                    throw invalid("Stroke version contains outer whitespace");
                }
            }
            var ids = new ArrayList<UUID>();
            old.forEach(l -> ids.add(l.assetId()));
            audio.forEach(l -> ids.add(l.assetId()));
            stroke.forEach(l -> ids.add(l.assetId()));
            var assets = lockAssets(ids);
            audio.forEach(l -> require(assets, l.assetId(), MediaType.AUDIO));
            for (var item : stroke) {
                require(assets, item.assetId(), MediaType.STROKE_DATA);
                validateStroke(assets.get(item.assetId()), item, content.strokeTarget(id, expected));
            }
            for (var l : old) {
                if (slot == MediaType.STROKE_DATA && l.mediaType() == MediaType.AUDIO) {
                    require(assets, l.assetId(), MediaType.AUDIO);
                }
                if (l.mediaType() != slot && eligible(assets, l.assetId(), l.mediaType())) {
                    media.insertCharacterLink(new CharacterLink(UUID.randomUUID(), id, revision, l.assetId(),
                        l.mediaType(), l.reading(), l.locale(), l.isDefault(), l.strokeVersion()));
                }
            }
            for (var l : audio) {
                media.insertCharacterLink(new CharacterLink(UUID.randomUUID(), id, revision, l.assetId(),
                    MediaType.AUDIO, l.reading(), l.locale(), l.isDefault(), null));
            }
            for (var l : stroke) {
                media.insertCharacterLink(new CharacterLink(UUID.randomUUID(), id, revision, l.assetId(),
                    MediaType.STROKE_DATA, null, null, false, l.strokeVersion()));
            }
        });
        var result=characterView(id,next,media.characterLinks(id,next));
        audit.record(actor,"CHARACTER_MEDIA_REPLACED","CHARACTER",id,characterView(id,expected,old),result,slot.name());
        return result;
    }
    @Override @Transactional(isolation=Isolation.REPEATABLE_READ)
    public MediaCoverage coverage(UUID actor,UUID level,UUID draft){
        audit.requireAdmin(actor);
        content.requireDraftLevel(draft, level);
        return media.coverage(level,draft);
    }
}
