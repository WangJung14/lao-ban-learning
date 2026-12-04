package com.laoban.media.application.port.in;

import com.laoban.media.domain.MediaFormat;

import java.util.UUID;

public interface PublicMediaService {
    record Content(byte[] bytes, MediaFormat format, String sha256) {}

    Content content(UUID assetId);
}
