package com.laoban.media.application.port.out;

import com.laoban.media.application.model.MediaRecords.AssetFilter;
import com.laoban.media.application.model.MediaRecords.AssetRow;
import com.laoban.media.application.model.MediaRecords.CharacterLink;
import com.laoban.media.application.model.MediaRecords.ObjectRow;
import com.laoban.media.application.model.MediaRecords.Page;
import com.laoban.media.application.model.MediaRecords.Reference;
import com.laoban.media.application.model.MediaRecords.UploadRow;
import com.laoban.media.application.model.MediaRecords.WordLink;
import com.laoban.media.domain.MediaAssetState;
import com.laoban.media.domain.MediaDeclaration;
import com.laoban.media.domain.StorageKey;
import com.laoban.media.domain.StoredObject;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Trusted persistence port. Application owns authorization, audit, locks and transactions. */
public interface MediaRepository {
    boolean insertUpload(UUID id, UUID actor, UUID key, MediaDeclaration declaration);
    Optional<UploadRow> upload(UUID id, boolean lock);
    Optional<UploadRow> uploadByKey(UUID actor, UUID key);
    boolean matchesDeclaration(UUID upload, MediaDeclaration declaration);
    boolean markUploaded(UUID upload);
    boolean complete(UUID upload, UUID asset);
    boolean fail(UUID upload, String code);
    boolean expire(UUID upload);
    List<UUID> cleanupCandidates(UUID after, int limit);

    boolean insertObject(UUID id, StoredObject object);
    Optional<ObjectRow> object(StorageKey key);
    void insertAsset(UUID id, UUID object, UUID actor, MediaDeclaration declaration);
    Optional<AssetRow> asset(UUID id, boolean lock);
    Optional<AssetRow> assetForPreview(UUID id);
    Page<AssetRow> assets(AssetFilter filter, int page, int size);
    boolean review(UUID asset, long expectedVersion, UUID actor, MediaAssetState.Review decision, String reason);
    boolean rights(UUID asset, long expectedVersion, UUID actor, MediaAssetState.Rights decision, String reason);
    boolean archive(UUID asset, long expectedVersion, UUID actor);
    Page<Reference> references(UUID asset, int page, int size);

    com.laoban.media.application.model.MediaCoverage coverage(UUID level, UUID draft);
    List<WordLink> wordLinks(UUID word, int revision);
    List<CharacterLink> characterLinks(UUID character, int revision);
    void insertWordLink(WordLink link);
    void insertCharacterLink(CharacterLink link);
}
