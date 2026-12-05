package com.laoban.offline;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.audit.application.port.in.AuditService;
import com.laoban.audit.domain.AuditException;
import com.laoban.media.application.port.in.PublicMediaService;
import com.laoban.offline.application.port.in.OfflinePackageService.Artifact;
import com.laoban.offline.application.port.in.OfflinePackageService.Metadata;
import com.laoban.offline.application.port.out.OfflinePackageRepository;
import com.laoban.offline.application.port.out.OfflinePackageRepository.Policy;
import com.laoban.offline.application.port.out.OfflinePackageRepository.Release;
import com.laoban.offline.application.service.OfflinePackageServiceImpl;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.util.*;

class OfflinePackageAuthorizationTest {
    @Test
    void cachedPackageStillRequiresAdminAtFinalDecision() throws Exception {
        var repository = mock(OfflinePackageRepository.class);
        var audit = mock(AuditService.class);
        var media = mock(PublicMediaService.class);
        var transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenAnswer(i -> new SimpleTransactionStatus());
        var service =
                new OfflinePackageServiceImpl(
                        repository, audit, media, new ObjectMapper(), transactions);
        UUID actor = UUID.randomUUID(), release = UUID.randomUUID(), id = UUID.randomUUID();
        byte[] bytes = {1, 2, 3};
        String hash =
                HexFormat.of()
                        .formatHex(
                                java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
        String rights = "a".repeat(64);
        var policy =
                new Policy(
                        new Release(
                                release,
                                UUID.randomUUID(),
                                "v1",
                                "b".repeat(64),
                                1,
                                1,
                                1,
                                UUID.randomUUID()),
                        List.of(),
                        rights);
        var metadata = new Metadata(id, release, hash, bytes.length, Map.of(), "/offline/" + id);
        when(repository.activeUser(actor)).thenReturn(true);
        when(repository.policy(release)).thenReturn(Optional.of(policy));
        when(repository.existing(release, rights)).thenReturn(Optional.of(metadata));
        when(repository.storedRights(id)).thenReturn(Optional.of(rights));
        when(repository.artifact(id)).thenReturn(Optional.of(new Artifact(metadata, bytes)));
        doNothing()
                .doThrow(new AuditException(AuditException.Kind.FORBIDDEN, "Demoted"))
                .when(audit)
                .requireAdmin(actor);
        assertThatThrownBy(() -> service.build(actor, release)).isInstanceOf(AuditException.class);
        verify(audit, times(2)).requireAdmin(actor);
        verify(repository, never()).discardCorrupt(any(), any(), any());
        verifyNoInteractions(media);
    }
}
