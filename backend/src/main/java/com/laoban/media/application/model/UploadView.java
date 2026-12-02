package com.laoban.media.application.model;

import com.laoban.media.domain.MediaFormat;
import com.laoban.media.domain.MediaUploadStatus;

import java.time.Instant;
import java.util.UUID;

public record UploadView(
        UUID id, MediaUploadStatus status, MediaFormat format, long sizeBytes,
        String sha256, Instant createdAt, Instant expiresAt, Instant uploadedAt,
        Instant terminalAt, UUID assetId, String failureCode
) {
    public static UploadView from(MediaRecords.UploadRow row) {
        return new UploadView(row.id(), row.status(), row.object().key().format(),
            row.object().sizeBytes(), row.object().key().sha256(), row.createdAt(),
            row.expiresAt(), row.uploadedAt(), row.terminalAt(), row.assetId(), row.failureCode());
    }

    public record Initialization(UploadView upload, boolean created) {}
}
