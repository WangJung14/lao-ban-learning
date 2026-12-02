package com.laoban.media.infrastructure.storage;

import com.laoban.media.application.port.out.MediaStorage;
import com.laoban.media.domain.StorageKey;
import com.laoban.media.domain.StoredObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public final class LocalMediaStorage implements MediaStorage {

    private static final int BUFFER_SIZE = 8192;
    private final Path root;

    public LocalMediaStorage(Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    @Override
    public StoredObject store(
            StorageKey key,
            long expectedSize,
            InputStream content
    ) throws IOException {
        validateSize(key, expectedSize);
        Path target = resolve(key, true);
        Path temporary = Files.createTempFile(target.getParent(), ".upload-", ".tmp");
        try {
            writeVerified(temporary, key, expectedSize, content);
            forceFile(temporary);
            publish(temporary, target, key, expectedSize);
            return new StoredObject(key, expectedSize);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    @Override
    public InputStream open(StorageKey key) throws IOException {
        Path target = resolve(key, false);
        requireRegularFile(target);
        return Files.newInputStream(target, LinkOption.NOFOLLOW_LINKS);
    }

    @Override
    public boolean exists(StorageKey key) throws IOException {
        Path target = resolve(key, false);
        if (Files.notExists(target, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        requireRegularFile(target);
        return true;
    }

    private Path resolve(StorageKey key, boolean create) throws IOException {
        if (create) {
            Files.createDirectories(root);
        }
        checkDirectory(root);
        Path directory = root.resolve(key.format().directory());
        Path partition = directory.resolve(key.sha256().substring(0, 2));
        ensureDirectory(directory, create);
        ensureDirectory(partition, create);

        Path target = root.resolve(key.relativePath()).normalize();
        if (!target.startsWith(root)) {
            throw new IOException("Invalid storage path");
        }
        return target;
    }

    private void ensureDirectory(Path path, boolean create) throws IOException {
        if (create) {
            try {
                Files.createDirectory(path);
            } catch (FileAlreadyExistsException ignored) {
                // The existing object is checked without following symlinks below.
            }
        }
        checkDirectory(path);
    }

    private void checkDirectory(Path path) throws IOException {
        if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)
                && !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Unsafe storage directory");
        }
    }

    private void requireRegularFile(Path file) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Missing or unsafe stored object");
        }
    }

    private void validateSize(StorageKey key, long size) {
        if (size <= 0 || size > key.format().maxBytes()) {
            throw new IllegalArgumentException("Media size outside allowed range");
        }
    }

    private void writeVerified(
            Path temporary,
            StorageKey key,
            long expectedSize,
            InputStream content
    ) throws IOException {
        MessageDigest digest = newDigest();
        long total = 0;
        byte[] buffer = new byte[BUFFER_SIZE];
        try (OutputStream output = Files.newOutputStream(temporary)) {
            int count;
            while ((count = content.read(buffer)) != -1) {
                total += count;
                if (total > expectedSize) {
                    throw new IOException("Media exceeds declared size");
                }
                digest.update(buffer, 0, count);
                output.write(buffer, 0, count);
            }
        }
        if (total != expectedSize || !matches(key, digest)) {
            throw new IOException("Media size or checksum mismatch");
        }
    }

    private void forceFile(Path file) throws IOException {
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.WRITE)) {
            channel.force(true);
        }
    }

    private void publish(
            Path temporary,
            Path target,
            StorageKey key,
            long expectedSize
    ) throws IOException {
        try {
            // Hard-link publication is atomic and never replaces an existing object.
            Files.createLink(target, temporary);
        } catch (FileAlreadyExistsException ignored) {
            verifyExisting(target, key, expectedSize);
        } catch (UnsupportedOperationException unsupported) {
            throw new IOException("Storage filesystem must support hard links", unsupported);
        }
    }

    private void verifyExisting(Path target, StorageKey key, long size)
            throws IOException {
        requireRegularFile(target);
        if (Files.size(target) != size) {
            throw new IOException("Existing media object size mismatch");
        }
        MessageDigest digest = newDigest();
        try (InputStream input = Files.newInputStream(target, LinkOption.NOFOLLOW_LINKS)) {
            byte[] buffer = new byte[BUFFER_SIZE];
            long total = 0;
            int count;
            while ((count = input.read(buffer)) != -1) {
                total += count;
                if (total > size) {
                    throw new IOException("Existing object size changed");
                }
                digest.update(buffer, 0, count);
            }
            if (total != size || !matches(key, digest)) {
                throw new IOException("Existing media object checksum mismatch");
            }
        }
    }

    private boolean matches(StorageKey key, MessageDigest digest) {
        return key.sha256().equals(HexFormat.of().formatHex(digest.digest()));
    }

    private MessageDigest newDigest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }
}
