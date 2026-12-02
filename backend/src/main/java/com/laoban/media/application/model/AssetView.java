package com.laoban.media.application.model;

import com.fasterxml.jackson.databind.JsonNode;
import com.laoban.media.domain.MediaAssetState;
import com.laoban.media.domain.MediaDeclaration;
import com.laoban.media.domain.MediaFormat;
import com.laoban.media.domain.MediaType;
import java.time.Instant;
import java.util.UUID;

public record AssetView(UUID id, UUID objectId, MediaType mediaType, MediaFormat format,
        long sizeBytes, String sha256, MediaDeclaration.SourceType sourceType, String provider,
        String sourceReference, String licenseReference, JsonNode provenance,
        MediaAssetState.Status status, MediaAssetState.Review reviewStatus,
        MediaAssetState.Rights rightsStatus, long rowVersion, Instant createdAt, UUID createdBy,
        UUID reviewedBy, Instant reviewedAt, String reviewReason, UUID rightsBy,
        Instant rightsAt, String rightsReason, UUID archivedBy, Instant archivedAt) {
    public record Preview(MediaFormat format, byte[] bytes) {}
}
