package com.laoban.catalog.application.service;

import com.laoban.catalog.application.model.CatalogDtos.CharacterDetail;
import com.laoban.catalog.application.model.CatalogDtos.CharacterSummary;
import com.laoban.catalog.application.model.CatalogDtos.PublicRelease;
import com.laoban.catalog.application.model.CatalogDtos.RelatedWord;
import com.laoban.catalog.application.model.CatalogDtos.ResultPage;
import com.laoban.catalog.application.model.CatalogDtos.SearchItem;
import com.laoban.catalog.application.port.in.DictionaryService;
import com.laoban.catalog.application.port.out.DictionaryRepository;
import com.laoban.catalog.domain.CatalogException;
import com.laoban.catalog.domain.CatalogSearch;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class DictionaryServiceImpl implements DictionaryService {
    private final DictionaryRepository repository;

    public DictionaryServiceImpl(DictionaryRepository repository) {
        this.repository = repository;
    }

    public Optional<PublicRelease> release(UUID level) {
        return repository.release(level);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public ResultPage<CharacterSummary> characters(CatalogSearch search) {
        return repository.characters(search);
    }

    public Optional<CharacterDetail> character(UUID id, UUID release) {
        return repository.character(id, release);
    }

    public ResultPage<RelatedWord> related(UUID id, CatalogSearch search) {
        return repository.related(id, search);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public ResultPage<SearchItem> search(CatalogSearch search, String type) {
        if (search.keyword().isBlank() || !Set.of("WORD", "CHARACTER", "ALL").contains(type))
            throw new CatalogException(
                    CatalogException.Kind.INVALID, "Invalid search type or keyword");
        return repository.search(search, type);
    }
}
