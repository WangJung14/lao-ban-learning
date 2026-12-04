package com.laoban.catalog.application.port.out;

import com.laoban.catalog.application.model.CatalogDtos.*;
import com.laoban.catalog.domain.CatalogSearch;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CatalogRepository {
    List<Level> levels();

    Optional<Level> level(UUID id);

    Optional<List<Topic>> topics(UUID levelId);

    Page words(CatalogSearch search);

    Optional<WordDetail> detail(UUID id, UUID releaseId);

    default Optional<WordDetail> detail(UUID id) {
        return detail(id, null);
    }
}
