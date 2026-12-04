package com.laoban.release;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.laoban.audit.application.port.in.AuditService;
import com.laoban.release.application.port.out.ReleaseMediaIntegrity;
import com.laoban.release.application.port.out.ReleaseValidationRepository;
import com.laoban.release.application.service.ReleaseValidationServiceImpl;
import com.laoban.release.domain.ReleaseException;
import com.laoban.release.domain.ReleaseValidation.*;

import org.junit.jupiter.api.Test;

import java.util.*;

class ReleaseValidationServiceTest {
    @Test
    void staleDraftRejectedBeforeCandidateAndStorageReads() {
        var audit = mock(AuditService.class);
        var repository = mock(ReleaseValidationRepository.class);
        var integrity = mock(ReleaseMediaIntegrity.class);
        UUID actor = UUID.randomUUID(), level = UUID.randomUUID(), draft = UUID.randomUUID();
        when(repository.draft(level, draft))
                .thenReturn(
                        Optional.of(
                                new Draft(draft, level, 2, null, null, false, false, "release-1")));
        var service = new ReleaseValidationServiceImpl(audit, repository, integrity);
        assertThatThrownBy(() -> service.validate(actor, level, new Request(draft, 1, null)))
                .isInstanceOf(ReleaseException.class);
        verify(audit).requireAdmin(actor);
        verify(repository, never()).candidate(any());
        verifyNoInteractions(integrity);
    }
}
