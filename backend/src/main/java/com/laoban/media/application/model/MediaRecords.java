package com.laoban.media.application.model;

import com.laoban.media.domain.MediaAssetState;
import com.laoban.media.domain.MediaDeclaration;
import com.laoban.media.domain.MediaType;
import com.laoban.media.domain.MediaUploadStatus;
import com.laoban.media.domain.StoredObject;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class MediaRecords {
    private MediaRecords() {}

    public record ObjectRow(UUID id, StoredObject object, Instant createdAt) {}

    /** declaration is null only for a legacy V17 upload. */
    public record UploadRow(
            UUID id, UUID createdBy, UUID idempotencyKey, StoredObject object,
            MediaDeclaration declaration, MediaUploadStatus status, Instant createdAt,
            Instant expiresAt, Instant uploadedAt, Instant terminalAt,
            UUID assetId, String failureCode
    ) {}

    public record AssetRow(
            UUID id, ObjectRow object, MediaDeclaration declaration, MediaAssetState state,
            long rowVersion, UUID createdBy, Instant createdAt,
            UUID reviewedBy, Instant reviewedAt, String reviewReason,
            UUID rightsBy, Instant rightsAt, String rightsReason,
            UUID archivedBy, Instant archivedAt
    ) {}

    public record AssetFilter(
            MediaType mediaType, MediaAssetState.Status status,
            MediaAssetState.Review review, MediaAssetState.Rights rights, String sha256
    ) {}

    public enum OwnerType { WORD, CHARACTER }

    public record Reference(OwnerType ownerType, UUID ownerId, int revisionNo, UUID linkId, MediaType mediaType) {}

    public record Page<T>(List<T> items, int page, int size, long totalElements, long totalPages) {
        public Page {
            items = List.copyOf(items);
        }

        public Page(List<T> items, int page, int size, long totalElements) {
            this(items, page, size, totalElements, (totalElements + size - 1) / size);
        }
    }

    public record WordLink(
            UUID id, UUID wordId, int revisionNo, UUID assetId, MediaType mediaType,
            String reading, String locale, boolean isDefault, Integer position, String altText
    ) {}

    public record CharacterLink(
            UUID id, UUID characterId, int revisionNo, UUID assetId, MediaType mediaType,
            String reading, String locale, boolean isDefault, String strokeVersion
    ) {}
}
