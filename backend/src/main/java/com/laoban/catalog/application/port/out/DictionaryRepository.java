package com.laoban.catalog.application.port.out;

import com.laoban.catalog.application.model.CatalogDtos.CharacterDetail;
import com.laoban.catalog.application.model.CatalogDtos.CharacterSummary;
import com.laoban.catalog.application.model.CatalogDtos.PublicRelease;
import com.laoban.catalog.application.model.CatalogDtos.RelatedWord;
import com.laoban.catalog.application.model.CatalogDtos.ResultPage;
import com.laoban.catalog.application.model.CatalogDtos.SearchItem;
import com.laoban.catalog.domain.CatalogSearch;

import java.util.Optional;
import java.util.UUID;

public interface DictionaryRepository {
    Optional<PublicRelease> release(UUID level);

    ResultPage<CharacterSummary> characters(CatalogSearch search);

    Optional<CharacterDetail> character(UUID id, UUID release);

    ResultPage<RelatedWord> related(UUID id, CatalogSearch search);

    ResultPage<SearchItem> search(CatalogSearch search, String type);
}
