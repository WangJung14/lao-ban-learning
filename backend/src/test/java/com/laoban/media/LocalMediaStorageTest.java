package com.laoban.media;

import com.laoban.media.domain.MediaFormat;
import com.laoban.media.domain.StorageKey;
import com.laoban.media.infrastructure.storage.LocalMediaStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocalMediaStorageTest {

    @TempDir
    Path root;

    @Test
    void storesVerifiedBytesAndReusesIdenticalObject() throws Exception {
        byte[] content = bytes("synthetic storage bytes");
        StorageKey key = key(content);
        var storage = new LocalMediaStorage(root);
        assertThat(storage.exists(key)).isFalse();

        var first = storage.store(key, content.length, new ByteArrayInputStream(content));
        var second = storage.store(key, content.length, new ByteArrayInputStream(content));

        assertThat(first).isEqualTo(second);
        assertThat(storage.exists(key)).isTrue();
        try (var input = storage.open(key)) {
            assertThat(input.readAllBytes()).containsExactly(content);
        }
        try (var entries = Files.list(root.resolve(key.relativePath()).getParent())) {
            assertThat(entries.toList()).containsExactly(root.resolve(key.relativePath()));
        }
    }

    @Test
    void rejectsInvalidKeysChecksumAndDeclaredSize() throws Exception {
        assertThatThrownBy(() -> new StorageKey(MediaFormat.MP3, "../bad"))
                .isInstanceOf(IllegalArgumentException.class);

        byte[] content = bytes("synthetic storage bytes");
        StorageKey key = key(content);
        var storage = new LocalMediaStorage(root);

        assertThatThrownBy(() -> storage.store(
                key, content.length - 1, new ByteArrayInputStream(content)))
                .isInstanceOf(IOException.class);
        assertThatThrownBy(() -> storage.store(
                key, 3, new ByteArrayInputStream(bytes("bad"))))
                .isInstanceOf(IOException.class);
        assertThatThrownBy(() -> storage.store(
                key, MediaFormat.MP3.maxBytes() + 1, new ByteArrayInputStream(content)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(storage.exists(key)).isFalse();
        try (var entries = Files.list(root.resolve(key.relativePath()).getParent())) {
            assertThat(entries.toList()).isEmpty();
        }
    }

    @Test
    void neverOverwritesCorruptedExistingObject() throws Exception {
        byte[] content = bytes("original");
        StorageKey key = key(content);
        var storage = new LocalMediaStorage(root);
        storage.store(key, content.length, new ByteArrayInputStream(content));

        Path target = root.resolve(key.relativePath());
        Files.writeString(target, "corrupt!");
        assertThatThrownBy(() -> storage.store(
                key, content.length, new ByteArrayInputStream(content)))
                .isInstanceOf(IOException.class);
        assertThat(Files.readString(target)).isEqualTo("corrupt!");
    }

    @Test
    void concurrentIdenticalWritesProduceOneObject() throws Exception {
        byte[] content = bytes("concurrent synthetic bytes");
        StorageKey key = key(content);
        var storage = new LocalMediaStorage(root);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> storage.store(
                    key, content.length, new ByteArrayInputStream(content)));
            var second = executor.submit(() -> storage.store(
                    key, content.length, new ByteArrayInputStream(content)));

            assertThat(first.get(10, TimeUnit.SECONDS))
                    .isEqualTo(second.get(10, TimeUnit.SECONDS));
        }
        try (var entries = Files.list(root.resolve(key.relativePath()).getParent())) {
            assertThat(entries.toList()).containsExactly(root.resolve(key.relativePath()));
        }
    }

    private byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private StorageKey key(byte[] content) throws Exception {
        String digest = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(content)
        );
        return new StorageKey(MediaFormat.MP3, digest);
    }
}
