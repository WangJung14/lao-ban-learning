package com.laoban.catalog.application.port.out;

import com.laoban.catalog.application.model.CatalogDtos.*;
import com.laoban.catalog.domain.CatalogSearch;
import com.laoban.release.domain.ReleaseCommands.PublicRelease;

import java.util.Optional;
import java.util.UUID;

public interface DictionaryRepository {
    Optional<PublicRelease> release(UUID level);

    ResultPage<CharacterSummary> characters(CatalogSearch search);

    Optional<CharacterDetail> character(UUID id, UUID release);

    ResultPage<RelatedWord> related(UUID id, CatalogSearch search);

    ResultPage<SearchItem> search(CatalogSearch search, String type);
}
