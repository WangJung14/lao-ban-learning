package com.laoban.media.application.port.in;

import java.util.UUID;
import com.laoban.media.domain.MediaFormat;

public interface PublicMediaService {
    record Content(byte[] bytes,MediaFormat format,String sha256) {}
    Content content(UUID assetId);
}
