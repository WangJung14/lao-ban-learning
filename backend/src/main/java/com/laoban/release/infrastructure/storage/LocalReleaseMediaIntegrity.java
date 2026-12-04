package com.laoban.release.infrastructure.storage;

import com.laoban.media.application.port.out.MediaStorage;
import com.laoban.media.domain.MediaFormat;
import com.laoban.media.domain.StorageKey;
import com.laoban.release.application.port.out.ReleaseMediaIntegrity;
import com.laoban.release.domain.ReleaseException;
import com.laoban.release.domain.ReleaseValidation.Asset;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

@Component
public class LocalReleaseMediaIntegrity implements ReleaseMediaIntegrity {
    private final ObjectProvider<MediaStorage> storage;

    public LocalReleaseMediaIntegrity(ObjectProvider<MediaStorage> storage) {
        this.storage = storage;
    }

    @Override
    public boolean verify(Asset asset) {
        var adapter = storage.getIfAvailable();
        if (adapter == null)
            throw new ReleaseException(
                    ReleaseException.Kind.UNAVAILABLE, "Media storage unavailable");
        var key = new StorageKey(MediaFormat.valueOf(asset.format()), asset.sha256());
        try {
            if (!adapter.exists(key)) return false;
            var digest = MessageDigest.getInstance("SHA-256");
            try (var input = adapter.open(key)) {
                byte[] buffer = new byte[8192];
                long total = 0;
                int n;
                while ((n = input.read(buffer)) != -1) {
                    total += n;
                    if (total > asset.sizeBytes()) return false;
                    digest.update(buffer, 0, n);
                }
                return total == asset.sizeBytes()
                        && asset.sha256().equals(HexFormat.of().formatHex(digest.digest()));
            }
        } catch (IOException e) {
            throw new ReleaseException(
                    ReleaseException.Kind.UNAVAILABLE, "Media storage unavailable");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
