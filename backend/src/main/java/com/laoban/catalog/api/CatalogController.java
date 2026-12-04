package com.laoban.catalog.api;

import com.laoban.catalog.application.model.CatalogDtos.Level;
import com.laoban.catalog.application.model.CatalogDtos.Page;
import com.laoban.catalog.application.model.CatalogDtos.Topic;
import com.laoban.catalog.application.model.CatalogDtos.WordDetail;
import com.laoban.catalog.application.port.in.CatalogService;
import com.laoban.catalog.domain.CatalogSearch;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class CatalogController {
    private final CatalogService catalog;

    public CatalogController(CatalogService catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/levels")
    public List<Level> levels() {
        return catalog.levels();
    }

    @GetMapping("/levels/{id}")
    public Level level(@PathVariable UUID id) {
        return catalog.level(id)
                .orElseThrow(
                        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Level not found"));
    }

    @GetMapping("/topics")
    public List<Topic> topics(@RequestParam UUID levelId) {
        return catalog.topics(levelId)
                .orElseThrow(
                        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Level not found"));
    }

    @GetMapping("/words")
    public Page words(
            @RequestParam(defaultValue = "") String keyword,
            @RequestParam(required = false) UUID levelId,
            @RequestParam(required = false) UUID topicId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) UUID releaseId) {
        CatalogSearch search;
        try {
            search = new CatalogSearch(keyword, levelId, topicId, page, size, releaseId);
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, invalid.getMessage());
        }
        return catalog.words(search);
    }

    @GetMapping("/words/{id}")
    public WordDetail detail(
            @PathVariable UUID id, @RequestParam(required = false) UUID releaseId) {
        return catalog.detail(id, releaseId)
                .orElseThrow(
                        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Word not found"));
    }
}
