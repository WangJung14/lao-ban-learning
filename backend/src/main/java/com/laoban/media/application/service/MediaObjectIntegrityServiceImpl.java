package com.laoban.media.application.service;

import com.laoban.media.application.port.in.MediaObjectIntegrityService;
import com.laoban.media.application.port.out.MediaStorage;
import com.laoban.media.domain.MediaFormat;
import com.laoban.media.domain.StorageKey;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

@Service
public class MediaObjectIntegrityServiceImpl implements MediaObjectIntegrityService {
    private final ObjectProvider<MediaStorage> storage;

    public MediaObjectIntegrityServiceImpl(ObjectProvider<MediaStorage> storage) {
        this.storage = storage;
    }

    @Override
    public Result verify(String format, String sha256, long sizeBytes) {
        var adapter = storage.getIfAvailable();
        if (adapter == null) {
            return Result.UNAVAILABLE;
        }
        var key = new StorageKey(MediaFormat.valueOf(format), sha256);
        try {
            if (!adapter.exists(key)) {
                return Result.MISMATCH;
            }
            var digest = MessageDigest.getInstance("SHA-256");
            try (var input = adapter.open(key)) {
                byte[] buffer = new byte[8192];
                long total = 0;
                int n;
                while ((n = input.read(buffer)) != -1) {
                    total += n;
                    if (total > sizeBytes) {
                        return Result.MISMATCH;
                    }
                    digest.update(buffer, 0, n);
                }
                return total == sizeBytes
                                && sha256.equals(HexFormat.of().formatHex(digest.digest()))
                        ? Result.MATCH
                        : Result.MISMATCH;
            }
        } catch (IOException e) {
            return Result.UNAVAILABLE;
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
