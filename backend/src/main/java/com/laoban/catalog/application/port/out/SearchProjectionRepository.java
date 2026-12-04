package com.laoban.catalog.application.port.out;

import java.util.UUID;

public interface SearchProjectionRepository {
    void buildProjection(UUID releaseId);
}
