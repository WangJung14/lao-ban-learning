package com.laoban.media.application.service;

import com.laoban.audit.application.port.in.AuditService;
import com.laoban.media.application.model.MediaRecords.UploadRow;
import com.laoban.media.application.model.UploadView;
import com.laoban.media.application.port.in.MediaUploadService;
import com.laoban.media.application.port.out.MediaRepository;
import com.laoban.media.application.port.out.MediaStaging;
import com.laoban.media.application.port.out.MediaStorage;
import com.laoban.media.application.port.out.MediaUploadCodec;
import com.laoban.media.domain.MediaException;
import com.laoban.media.domain.MediaUploadStatus;
import com.laoban.media.domain.StoredObject;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

@Service
@Profile("local | test")
@ConditionalOnProperty(name = {"identity.enabled","media.storage.enabled"}, havingValue = "true")
public class MediaUploadServiceImpl implements MediaUploadService {
    private static final int MAX_DECLARATION = 64 * 1024;
    private final MediaRepository repository;
    private final MediaStorage storage;
    private final MediaStaging staging;
    private final MediaUploadCodec codec;
    private final AuditService audit;

    public MediaUploadServiceImpl(MediaRepository repository, MediaStorage storage,
                                  MediaStaging staging, MediaUploadCodec codec, AuditService audit) {
        this.repository = repository;
        this.storage = storage;
        this.staging = staging;
        this.codec = codec;
        this.audit = audit;
    }

    @Override
    @Transactional
    public UploadView.Initialization initialize(UUID actor, UUID key, InputStream body, long length) {
        audit.requireAdmin(actor);
        var declaration = codec.decode(readBounded(body, length, MAX_DECLARATION));
        UUID id = UUID.randomUUID();
        boolean created;
        try {
            created = repository.insertUpload(id, actor, key, declaration);
        } catch (IllegalArgumentException invalid) {
            throw new MediaException(MediaException.Kind.INVALID, "Invalid media declaration");
        }
        var row = repository.uploadByKey(actor, key).orElseThrow();
        if (!repository.matchesDeclaration(row.id(), declaration)) {
            throw conflict("Idempotency key already used with another declaration");
        }
        if (created) {
            audit.record(actor, "MEDIA_UPLOAD_INITIATED", "MEDIA_UPLOAD", row.id(), null, UploadView.from(row), null);
        }
        return new UploadView.Initialization(UploadView.from(row), created);
    }

    @Override
    @Transactional
    public UploadView get(UUID actor, UUID upload) {
        audit.requireAdmin(actor);
        var before = owned(actor, upload);
        if (!before.status().terminal() && repository.expire(upload)) {
            var after = owned(actor, upload);
            audit.record(actor, "MEDIA_UPLOAD_EXPIRED", "MEDIA_UPLOAD", upload,
                UploadView.from(before), UploadView.from(after), null);
            cleanupAfterCommit(after);
            return UploadView.from(after);
        }
        if (before.status().terminal()) {
            cleanupAfterCommit(before);
        }
        return UploadView.from(before);
    }

    @Override
    @Transactional(timeout = 30)
    public UploadView stage(UUID actor, UUID upload, InputStream body, long length) {
        audit.requireAdmin(actor);
        var before = owned(actor, upload);
        if (before.status() != MediaUploadStatus.COMPLETED) {
            requireActive(before);
        }
        byte[] bytes = readBounded(body, length, (int) before.object().key().format().maxBytes());
        verify(before.object(), bytes);
        if (before.status() == MediaUploadStatus.COMPLETED) {
            cleanupAfterCommit(before);
            return UploadView.from(before);
        }
        try {
            staging.store(upload, before.object(), bytes);
        } catch (IOException failure) {
            throw unavailable("Staging unavailable; retry upload");
        }
        if (before.status() == MediaUploadStatus.INITIATED) {
            if (!repository.markUploaded(upload)) {
                throw conflict("Upload expired or changed");
            }
            var after = owned(actor, upload);
            audit.record(actor, "MEDIA_UPLOAD_STAGED", "MEDIA_UPLOAD", upload,
                UploadView.from(before), UploadView.from(after), null);
            return UploadView.from(after);
        }
        return UploadView.from(before);
    }

    @Override
    @Transactional(timeout = 30)
    public UploadView complete(UUID actor, UUID upload) {
        audit.requireAdmin(actor);
        var before = owned(actor, upload);
        if (before.status() == MediaUploadStatus.COMPLETED) {
            cleanupAfterCommit(before);
            return UploadView.from(before);
        }
        requireActive(before);
        if (before.status() != MediaUploadStatus.UPLOADED) {
            throw conflict("Upload binary before completing");
        }
        byte[] bytes;
        try (InputStream input = staging.open(upload, before.object())) {
            bytes = input.readNBytes((int) before.object().sizeBytes() + 1);
        } catch (IOException failure) {
            throw unavailable("Staged content unavailable; retry PUT content");
        }
        verify(before.object(), bytes);
        try {
            storage.store(before.object().key(), before.object().sizeBytes(), new ByteArrayInputStream(bytes));
        } catch (IOException failure) {
            throw unavailable("Final storage unavailable; retry completion");
        }
        repository.insertObject(UUID.randomUUID(), before.object());
        var object = repository.object(before.object().key())
            .orElseThrow(() -> conflict("Canonical media object unavailable; retry completion"));
        if (!object.object().equals(before.object())) {
            throw conflict("Stored metadata differs from declaration");
        }
        UUID asset = UUID.randomUUID();
        repository.insertAsset(asset, object.id(), actor, before.declaration());
        if (!repository.complete(upload, asset)) {
            throw conflict("Upload expired or changed");
        }
        var after = owned(actor, upload);
        audit.record(actor, "MEDIA_UPLOAD_COMPLETED", "MEDIA_UPLOAD", upload,
            UploadView.from(before), UploadView.from(after), null);
        audit.record(actor, "MEDIA_ASSET_CREATED", "MEDIA_ASSET", asset, null,
            java.util.Map.of("uploadId",upload,"objectId",object.id(),"status","READY"), null);
        cleanupAfterCommit(after);
        return UploadView.from(after);
    }

    private UploadRow owned(UUID actor, UUID upload) {
        return repository.upload(upload, true)
            .filter(row -> row.createdBy().equals(actor))
            .orElseThrow(() -> new MediaException(MediaException.Kind.NOT_FOUND, "Upload not found"));
    }

    private static void requireActive(UploadRow row) {
        if (row.status().terminal() || row.declaration() == null
                || !row.expiresAt().isAfter(java.time.Instant.now())) {
            throw conflict("Upload expired, terminal or missing declaration; check upload state");
        }
    }

    private void verify(StoredObject object, byte[] bytes) {
        if (bytes.length != object.sizeBytes() || !digest(bytes).equals(object.key().sha256())) {
            throw new MediaException(MediaException.Kind.INVALID_BYTES, "Media size or checksum mismatch");
        }
        codec.validate(object.key().format(), bytes);
    }

    private static byte[] readBounded(InputStream body, long length, int limit) {
        if (length > limit) {
            throw new MediaException(MediaException.Kind.TOO_LARGE, "Request exceeds size limit");
        }
        try {
            byte[] bytes = body.readNBytes(limit + 1);
            if (bytes.length > limit) {
                throw new MediaException(MediaException.Kind.TOO_LARGE, "Request exceeds size limit");
            }
            return bytes;
        } catch (IOException failure) {
            throw unavailable("Request content could not be read");
        }
    }

    private static String digest(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    private void cleanupAfterCommit(UploadRow row) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    staging.discard(row.id(), row.object());
                } catch (IOException failure) {
                    // GET/replay can retry cleanup. Do not log private paths or fail a committed request.
                    LoggerFactory.getLogger(MediaUploadServiceImpl.class)
                        .warn("Media staging cleanup pending for upload {}", row.id());
                }
            }
        });
    }

    private static MediaException conflict(String message) {
        return new MediaException(MediaException.Kind.CONFLICT, message);
    }

    private static MediaException unavailable(String message) {
        return new MediaException(MediaException.Kind.UNAVAILABLE, message);
    }
}
