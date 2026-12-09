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
public class CatalogServiceImpl implements CatalogService {
    private final CatalogRepository repository;

    public CatalogServiceImpl(CatalogRepository repository) {
        this.repository = repository;
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Level> levels() {
        return repository.levels();
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Optional<Level> level(UUID id) {
        return repository.level(id);
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Optional<List<Topic>> topics(UUID levelId) {
        return repository.topics(levelId);
    }

    @Override
    public Page words(CatalogSearch search) {
        return repository.words(search);
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Optional<WordDetail> detail(UUID id, UUID releaseId) {
        return repository.detail(id, releaseId);
    }
}
