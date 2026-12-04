package com.laoban.media.application.service;

import com.laoban.media.application.port.in.PublicMediaService;
import com.laoban.media.application.port.out.MediaStorage;
import com.laoban.media.application.port.out.PublicMediaRepository;
import com.laoban.media.domain.MediaException;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

@Service
public class PublicMediaServiceImpl implements PublicMediaService {
    private final PublicMediaRepository repository;
    private final ObjectProvider<MediaStorage> storage;

    public PublicMediaServiceImpl(
            PublicMediaRepository repository, ObjectProvider<MediaStorage> storage) {
        this.repository = repository;
        this.storage = storage;
    }

    private static MediaException missing() {
        return new MediaException(MediaException.Kind.NOT_FOUND, "Media not available");
    }

    private static MediaException unavailable() {
        return new MediaException(MediaException.Kind.UNAVAILABLE, "Media storage unavailable");
    }

    @Transactional(readOnly = true)
    public Content content(UUID id) {
        var object = repository.eligible(id).orElseThrow(PublicMediaServiceImpl::missing);
        var adapter = storage.getIfAvailable();
        if (adapter == null) throw unavailable();
        if (object.sizeBytes() <= 0 || object.sizeBytes() > object.key().format().maxBytes())
            throw unavailable();
        byte[] bytes;
        try (var input = adapter.open(object.key())) {
            bytes = input.readNBytes(Math.toIntExact(object.sizeBytes() + 1));
            if (bytes.length != object.sizeBytes()
                    || !object.key()
                            .sha256()
                            .equals(
                                    HexFormat.of()
                                            .formatHex(
                                                    MessageDigest.getInstance("SHA-256")
                                                            .digest(bytes)))) throw unavailable();
        } catch (IOException e) {
            throw unavailable();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
        // READ COMMITTED: recheck visibility after I/O, before conditional response.
        if (!repository.eligible(id).filter(object::equals).isPresent()) throw missing();
        return new Content(bytes, object.key().format(), object.key().sha256());
    }
}
