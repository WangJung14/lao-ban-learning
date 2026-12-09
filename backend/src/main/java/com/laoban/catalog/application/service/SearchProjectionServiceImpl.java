package com.laoban.catalog.application.service;

import com.laoban.catalog.application.port.in.SearchProjectionService;
import com.laoban.catalog.application.port.out.SearchProjectionRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class SearchProjectionServiceImpl implements SearchProjectionService {
    private final SearchProjectionRepository repository;

    public SearchProjectionServiceImpl(SearchProjectionRepository repository) {
        this.repository = repository;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void build(UUID releaseId) {
        repository.buildProjection(releaseId);
    }
}
