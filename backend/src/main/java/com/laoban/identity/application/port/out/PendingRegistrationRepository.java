package com.laoban.identity.application.port.out;

import com.laoban.identity.domain.PendingRegistration;
import java.util.Optional;
import java.util.UUID;

public interface PendingRegistrationRepository {
    void save(UUID userId, PendingRegistration registration);
    Optional<PendingRegistration> find(UUID userId);
    void delete(UUID userId);
}
