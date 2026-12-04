package com.laoban.release.infrastructure.storage;

import com.laoban.media.application.port.in.MediaObjectIntegrityService;
import com.laoban.release.application.port.out.ReleaseMediaIntegrity;
import com.laoban.release.domain.ReleaseException;
import com.laoban.release.domain.ReleaseValidation.Asset;

import org.springframework.stereotype.Component;

@Component
public class LocalReleaseMediaIntegrity implements ReleaseMediaIntegrity {
    private final MediaObjectIntegrityService media;

    public LocalReleaseMediaIntegrity(MediaObjectIntegrityService media) {
        this.media = media;
    }

    @Override
    public boolean verify(Asset asset) {
        return switch (media.verify(asset.format(), asset.sha256(), asset.sizeBytes())) {
            case MATCH -> true;
            case MISMATCH -> false;
            case UNAVAILABLE ->
                    throw new ReleaseException(
                            ReleaseException.Kind.UNAVAILABLE, "Media storage unavailable");
        };
    }
}
