package com.laoban.release.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.laoban.release.application.port.out.ReleaseMediaIntegrity;
import com.laoban.release.domain.ReleaseValidation.Asset;
import com.laoban.release.domain.ReleaseValidation.Candidate;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

class ReleaseAssetChecksTest {
    @Test
    void verifiesEachObjectOnceButReportsEveryInvalidAsset() {
        var integrity = mock(ReleaseMediaIntegrity.class);
        String hash = "a".repeat(64);
        var first = asset(hash, 10);
        var duplicate = asset(hash, 10);
        var otherSize = asset(hash, 11);
        when(integrity.verify(first)).thenReturn(false);
        when(integrity.verify(otherSize)).thenReturn(true);

        var candidate =
                new Candidate(
                        null,
                        "{}",
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(first, duplicate, otherSize),
                        List.of());

        assertThat(ReleaseAssetChecks.invalidAssets(candidate, integrity))
                .containsExactlyInAnyOrder(first.id(), duplicate.id());
        verify(integrity).verify(first);
        verify(integrity).verify(otherSize);
        verifyNoMoreInteractions(integrity);
    }

    private static Asset asset(String hash, long size) {
        return new Asset(
                UUID.randomUUID(), 1, "MP3", hash, size, "READY", "APPROVED", "CLEARED");
    }
}
