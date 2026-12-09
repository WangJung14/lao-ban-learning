package com.laoban.catalog.application.port.in;

import java.util.UUID;

public interface SearchProjectionService {
    void build(UUID releaseId);
}
