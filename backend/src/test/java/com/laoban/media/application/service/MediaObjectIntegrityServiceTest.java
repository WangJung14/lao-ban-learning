package com.laoban.media.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.laoban.media.application.port.in.MediaObjectIntegrityService.Result;
import com.laoban.media.application.port.out.MediaStorage;
import com.laoban.media.domain.MediaFormat;
import com.laoban.media.domain.StorageKey;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.HexFormat;

class MediaObjectIntegrityServiceTest {
    @Test
    void distinguishesMissingCorruptAndUnavailableStorage() throws Exception {
        byte[] bytes = {1, 2, 3};
        String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        var key = new StorageKey(MediaFormat.MP3, sha);
        @SuppressWarnings("unchecked")
        ObjectProvider<MediaStorage> provider = mock(ObjectProvider.class);
        var service = new MediaObjectIntegrityServiceImpl(provider);
        assertThat(service.verify("MP3", sha, 3)).isEqualTo(Result.UNAVAILABLE);

        MediaStorage storage = mock(MediaStorage.class);
        when(provider.getIfAvailable()).thenReturn(storage);
        when(storage.exists(key)).thenReturn(false);
        assertThat(service.verify("MP3", sha, 3)).isEqualTo(Result.MISMATCH);

        when(storage.exists(key)).thenReturn(true);
        when(storage.open(key)).thenAnswer(invocation -> new ByteArrayInputStream(bytes));
        assertThat(service.verify("MP3", sha, 3)).isEqualTo(Result.MATCH);
        assertThat(service.verify("MP3", sha, 2)).isEqualTo(Result.MISMATCH);
        assertThat(service.verify("MP3", sha, 4)).isEqualTo(Result.MISMATCH);

        when(storage.open(key)).thenReturn(new ByteArrayInputStream(new byte[] {1, 2, 4}));
        assertThat(service.verify("MP3", sha, 3)).isEqualTo(Result.MISMATCH);
        when(storage.open(key)).thenThrow(new IOException("synthetic unavailable"));
        assertThat(service.verify("MP3", sha, 3)).isEqualTo(Result.UNAVAILABLE);
    }
}
