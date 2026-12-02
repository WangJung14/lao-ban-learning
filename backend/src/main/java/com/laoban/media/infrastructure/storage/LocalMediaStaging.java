package com.laoban.media.infrastructure.storage;

import com.laoban.media.application.port.out.MediaStaging;
import com.laoban.media.domain.StoredObject;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/** Private, upload-specific storage. Never deletes a finalized object. */
public final class LocalMediaStaging implements MediaStaging {
    private final Path root;

    public LocalMediaStaging(Path root) {
        this.root = root.toAbsolutePath().normalize().resolve("staging");
    }

    private Path directory(UUID upload) throws IOException {
        Path directory = root.resolve(upload.toString());
        SafeMediaPaths.directories(directory, false);
        return directory;
    }

    @Override
    public void store(UUID upload, StoredObject object, byte[] bytes) throws IOException {
        new LocalMediaStorage(directory(upload)).store(object.key(), object.sizeBytes(),
            new ByteArrayInputStream(bytes));
    }

    @Override
    public InputStream open(UUID upload, StoredObject object) throws IOException {
        return new LocalMediaStorage(directory(upload)).open(object.key());
    }

    @Override
    public void discard(UUID upload, StoredObject object) throws IOException {
        Path dir = directory(upload);
        Path kind = dir.resolve(object.key().format().directory());
        Path partition = kind.resolve(object.key().sha256().substring(0, 2));
        SafeMediaPaths.directories(partition, false);
        Path file = dir.resolve(object.key().relativePath());
        if (Files.exists(file, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            SafeMediaPaths.regular(file);
            Files.delete(file);
        }
        Files.deleteIfExists(partition);
        Files.deleteIfExists(kind);
        Files.deleteIfExists(dir);
    }
}
