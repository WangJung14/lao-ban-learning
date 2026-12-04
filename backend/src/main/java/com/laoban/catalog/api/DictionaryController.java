package com.laoban.catalog.api;

import com.laoban.catalog.application.model.CatalogDtos.*;
import com.laoban.catalog.application.port.in.DictionaryService;
import com.laoban.catalog.domain.CatalogSearch;
import com.laoban.release.domain.ReleaseCommands.PublicRelease;
import com.laoban.release.domain.ReleaseException;

import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class DictionaryController {
    private final DictionaryService service;

    public DictionaryController(DictionaryService service) {
        this.service = service;
    }

    private static CatalogSearch query(
            String keyword, UUID level, UUID topic, int page, int size, UUID release) {
        try {
            return new CatalogSearch(keyword, level, topic, page, size, release);
        } catch (IllegalArgumentException e) {
            throw new ReleaseException(ReleaseException.Kind.INVALID, e.getMessage());
        }
    }

    private static ReleaseException missing() {
        return new ReleaseException(ReleaseException.Kind.NOT_FOUND, "Published content not found");
    }

    @GetMapping("/levels/{id}/release")
    public PublicRelease release(@PathVariable UUID id) {
        return service.release(id).orElseThrow(DictionaryController::missing);
    }

    @GetMapping("/characters")
    public ResultPage<CharacterSummary> characters(
            @RequestParam(defaultValue = "") String keyword,
            @RequestParam(required = false) UUID levelId,
            @RequestParam(required = false) UUID topicId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) UUID releaseId) {
        return service.characters(query(keyword, levelId, topicId, page, size, releaseId));
    }

    @GetMapping("/characters/{id}")
    public CharacterDetail character(
            @PathVariable UUID id, @RequestParam(required = false) UUID releaseId) {
        return service.character(id, releaseId).orElseThrow(DictionaryController::missing);
    }

    @GetMapping("/characters/{id}/words")
    public ResultPage<RelatedWord> related(
            @PathVariable UUID id,
            @RequestParam(required = false) UUID releaseId,
            @RequestParam(required = false) UUID levelId,
            @RequestParam(required = false) UUID topicId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.related(id, query("", levelId, topicId, page, size, releaseId));
    }

    @GetMapping("/search")
    public ResultPage<SearchItem> search(
            @RequestParam String keyword,
            @RequestParam(defaultValue = "ALL") String type,
            @RequestParam(required = false) UUID levelId,
            @RequestParam(required = false) UUID topicId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) UUID releaseId) {
        return service.search(query(keyword, levelId, topicId, page, size, releaseId), type);
    }
}
