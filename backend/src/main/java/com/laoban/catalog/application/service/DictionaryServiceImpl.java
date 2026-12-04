package com.laoban.catalog.application.service;

import com.laoban.catalog.application.model.CatalogDtos.*;
import com.laoban.catalog.application.port.in.DictionaryService;
import com.laoban.catalog.application.port.out.DictionaryRepository;
import com.laoban.catalog.domain.CatalogSearch;
import com.laoban.release.domain.ReleaseCommands.PublicRelease;
import com.laoban.release.domain.ReleaseException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

import java.util.*;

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

    public ResultPage<CharacterSummary> characters(CatalogSearch search) {
        return repository.characters(search);
    }

    public Optional<CharacterDetail> character(UUID id, UUID release) {
        return repository.character(id, release);
    }

    public ResultPage<RelatedWord> related(UUID id, CatalogSearch search) {
        return repository.related(id, search);
    }

    public ResultPage<SearchItem> search(CatalogSearch search, String type) {
        if (search.keyword().isBlank() || !Set.of("WORD", "CHARACTER", "ALL").contains(type))
            throw new ReleaseException(
                    ReleaseException.Kind.INVALID, "Invalid search type or keyword");
        return repository.search(search, type);
    }
}
