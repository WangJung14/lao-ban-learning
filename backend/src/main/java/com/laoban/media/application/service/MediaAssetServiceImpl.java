package com.laoban.media.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.audit.application.port.in.AuditService;
import com.laoban.media.application.model.AssetView;
import com.laoban.media.application.model.MediaRecords.*;
import com.laoban.media.application.port.in.MediaAssetService;
import com.laoban.media.application.port.out.MediaRepository;
import com.laoban.media.application.port.out.MediaStorage;
import com.laoban.media.domain.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

@Service
@Profile("local | test")
@ConditionalOnProperty(name={"identity.enabled","media.storage.enabled"}, havingValue="true")
public class MediaAssetServiceImpl implements MediaAssetService {
    private final MediaRepository repository;
    private final MediaStorage storage;
    private final AuditService audit;
    private final ObjectMapper json;

    public MediaAssetServiceImpl(MediaRepository repository, MediaStorage storage, AuditService audit, ObjectMapper json) {
        this.repository=repository; this.storage=storage; this.audit=audit; this.json=json;
    }

    private AssetRow find(UUID id, boolean lock) {
        return repository.asset(id,lock).orElseThrow(()->new MediaException(MediaException.Kind.NOT_FOUND,"Media asset not found"));
    }
    private AssetView view(AssetRow row) {
        var d=row.declaration(); var object=row.object().object(); var state=row.state();
        try {
            return new AssetView(row.id(),row.object().id(),MediaType.of(object.key().format()),object.key().format(),
                object.sizeBytes(),object.key().sha256(),d.sourceType(),d.provider(),d.sourceReference(),d.licenseReference(),
                json.readTree(d.provenanceJson()),state.status(),state.review(),state.rights(),row.rowVersion(),
                row.createdAt(),row.createdBy(),row.reviewedBy(),row.reviewedAt(),row.reviewReason(),row.rightsBy(),
                row.rightsAt(),row.rightsReason(),row.archivedBy(),row.archivedAt());
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new IllegalStateException("Invalid persisted provenance",ex);
        }
    }
    private static void page(int page,int size) {
        if(page<0||page>10000||size<1||size>100) throw invalid("Invalid pagination");
    }
    private static MediaException invalid(String msg){return new MediaException(MediaException.Kind.INVALID,msg);}
    private static MediaException conflict(String msg){return new MediaException(MediaException.Kind.CONFLICT,msg);}
    private static String reason(String reason){
        if(reason==null||reason.isBlank()||reason.length()>500||reason.codePoints().anyMatch(Character::isISOControl))
            throw invalid("Valid reason required");
        return reason.strip();
    }
    @Override @Transactional(isolation=Isolation.REPEATABLE_READ)
    public Page<AssetView> list(UUID actor,AssetFilter filter,int page,int size){
        audit.requireAdmin(actor);page(page,size);
        if(filter!=null&&filter.sha256()!=null&&!filter.sha256().matches("[0-9a-f]{64}"))throw invalid("Invalid checksum filter");
        var rows=repository.assets(filter,page,size);
        return new Page<>(rows.items().stream().map(this::view).toList(),page,size,rows.totalElements());
    }
    @Override @Transactional
    public AssetView get(UUID actor,UUID id){audit.requireAdmin(actor);return view(find(id,false));}
    @Override @Transactional
    public AssetView.Preview preview(UUID actor,UUID id){
        audit.requireAdmin(actor);var row=find(id,true);
        if(row.state().status()!=MediaAssetState.Status.READY)throw conflict("Archived media cannot be previewed");
        var object=row.object().object();
        try(var input=storage.open(object.key())){
            byte[] bytes=input.readNBytes((int)object.sizeBytes()+1);
            String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            if(bytes.length!=object.sizeBytes()||!hash.equals(object.key().sha256()))throw new IOException("Invalid stored bytes");
            return new AssetView.Preview(object.key().format(),bytes);
        }catch(IOException|NoSuchAlgorithmException e){throw new MediaException(MediaException.Kind.UNAVAILABLE,"Media bytes unavailable");}
    }
    @Override @Transactional(isolation=Isolation.REPEATABLE_READ)
    public Page<Reference> references(UUID actor,UUID id,int page,int size){
        audit.requireAdmin(actor);page(page,size);find(id,false);return repository.references(id,page,size);
    }
    private AssetRow before(UUID actor,UUID id,long version){
        audit.requireAdmin(actor);if(version<1)throw invalid("Expected version required");
        var row=find(id,true);
        if(row.rowVersion()!=version||row.state().status()!=MediaAssetState.Status.READY)throw conflict("Asset version or state changed");
        return row;
    }
    private AssetView changed(UUID actor,AssetRow before,boolean changed,String action,String reason){
        if(!changed)throw conflict("Asset version or state changed");
        var after=view(find(before.id(),false));
        audit.record(actor,action,"MEDIA_ASSET",before.id(),view(before),after,reason);
        return after;
    }
    @Override @Transactional
    public AssetView review(UUID actor,UUID id,long version,MediaAssetState.Review decision,String raw){
        var before=before(actor,id,version);String reason=reason(raw);
        if(decision==null||decision==MediaAssetState.Review.PENDING_REVIEW)throw invalid("Explicit review decision required");
        return changed(actor,before,repository.review(id,version,actor,decision,reason),"MEDIA_REVIEWED",reason);
    }
    @Override @Transactional
    public AssetView rights(UUID actor,UUID id,long version,MediaAssetState.Rights decision,String raw){
        var before=before(actor,id,version);String reason=reason(raw);
        if(decision==null||decision==MediaAssetState.Rights.PENDING)throw invalid("Explicit rights decision required");
        return changed(actor,before,repository.rights(id,version,actor,decision,reason),"MEDIA_RIGHTS_DECIDED",reason);
    }
    @Override @Transactional
    public AssetView archive(UUID actor,UUID id,long version,String raw){
        var before=before(actor,id,version);String reason=reason(raw);
        return changed(actor,before,repository.archive(id,version,actor),"MEDIA_ARCHIVED",reason);
    }
}
