package com.laoban.offline.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.laoban.offline.application.port.in.OfflineCatalogRightsReader.AssetPin;
import com.laoban.offline.application.port.out.OfflinePackageRepository;
import com.laoban.offline.application.port.out.OfflinePackageRepository.Asset;
import com.laoban.offline.application.port.out.OfflinePackageRepository.Policy;
import com.laoban.offline.application.port.out.OfflinePackageRepository.Release;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

class OfflineCatalogRightsReaderTest {
    @Test
    void returnsExistingDigestOnlyForExactCurrentPins() {
        var repository = mock(OfflinePackageRepository.class);
        var reader = new OfflineCatalogRightsReaderImpl(repository);
        UUID release = UUID.randomUUID(),
                level = UUID.randomUUID(),
                text = UUID.randomUUID(),
                asset = UUID.randomUUID(),
                decision = UUID.randomUUID();
        String content = "a".repeat(64);
        String bytes = "b".repeat(64);
        String digest = "c".repeat(64);
        var current = new Asset(asset, 2, "MP3", bytes, 20, decision, true);
        var pin = new AssetPin(asset, 2, "MP3", bytes, 20, decision, true);
        when(repository.policy(release))
                .thenReturn(
                        Optional.of(
                                new Policy(
                                        new Release(release, level, "v1", content, 1, 1, 1, text),
                                        List.of(current),
                                        digest)));
        assertThat(reader.currentDigest(release, level, content, text, List.of(pin)))
                .contains(digest);
        assertThat(reader.currentDigest(release, level, content, null, List.of(pin))).isEmpty();
        assertThat(reader.currentDigest(release, level, bytes, text, List.of(pin))).isEmpty();
        var stale = new AssetPin(asset, 2, "MP3", bytes, 20, UUID.randomUUID(), true);
        assertThat(reader.currentDigest(release, level, content, text, List.of(stale))).isEmpty();
        when(repository.policy(release)).thenReturn(Optional.empty());
        assertThat(reader.currentDigest(release, level, content, text, List.of(pin))).isEmpty();
    }
}
