package com.laoban.catalog.application.service;

import com.laoban.catalog.application.model.CatalogDtos.*;
import com.laoban.catalog.application.port.in.CatalogService;
import com.laoban.catalog.application.port.out.CatalogRepository;
import com.laoban.catalog.domain.CatalogSearch;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class CatalogServiceImpl implements CatalogService {
    private final CatalogRepository repository;

    public CatalogServiceImpl(CatalogRepository repository) {
        this.repository = repository;
    }

    @Override
    public List<Level> levels() {
        return repository.levels();
    }

    @Override
    public Optional<Level> level(UUID id) {
        return repository.level(id);
    }

    @Override
    public Optional<List<Topic>> topics(UUID levelId) {
        return repository.topics(levelId);
    }

    @Override
    public Page words(CatalogSearch search) {
        return repository.words(search);
    }

    @Override
    public Optional<WordDetail> detail(UUID id, UUID releaseId) {
        return repository.detail(id, releaseId);
    }
}
