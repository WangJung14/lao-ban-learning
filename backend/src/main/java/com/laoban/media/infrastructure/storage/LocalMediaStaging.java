package com.laoban.media.infrastructure.storage;

import com.laoban.media.application.port.out.MediaStaging;
import com.laoban.media.domain.StoredObject;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.UUID;

/** Private, upload-specific storage. Never deletes a finalized object. */
public final class LocalMediaStaging implements MediaStaging {
    private final Path root;

    public LocalMediaStaging(Path root) {
        this.root = root.toAbsolutePath().normalize().resolve("staging");
    }

    private Path directory(UUID upload) throws IOException {
        Path parent = root.getParent();
        for (Path path : new Path[]{parent, root, root.resolve(upload.toString())}) {
            if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)
                    && !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Unsafe staging directory");
            }
        }
        return root.resolve(upload.toString());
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
        for (Path path : new Path[]{kind, partition}) {
            if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)
                    && !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Unsafe staging directory");
            }
        }
        Files.deleteIfExists(dir.resolve(object.key().relativePath()));
        Files.deleteIfExists(partition);
        Files.deleteIfExists(kind);
        Files.deleteIfExists(dir);
    }
}
