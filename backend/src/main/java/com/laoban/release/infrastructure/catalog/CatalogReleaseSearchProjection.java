package com.laoban.release.infrastructure.catalog;

import com.laoban.catalog.application.port.in.SearchProjectionService;
import com.laoban.release.application.port.out.ReleaseSearchProjection;

import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class CatalogReleaseSearchProjection implements ReleaseSearchProjection {
    private final SearchProjectionService catalog;

    public CatalogReleaseSearchProjection(SearchProjectionService catalog) {
        this.catalog = catalog;
    }

    @Override
    public void build(UUID releaseId) {
        catalog.build(releaseId);
    }
}
