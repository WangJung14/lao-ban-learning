package com.laoban.catalog.application.model;

import java.util.List;
import java.util.UUID;

public final class CatalogDtos {
    private CatalogDtos() {}
    public record Level(UUID id, String name, String description, UUID curriculumId, long wordCount, String publishedVersion) {}
    public record Topic(UUID id, UUID levelId, String name, long wordCount) {}
    public record Word(UUID id, String hanzi, String pinyin, String meaningVi, UUID levelId, String levelName) {}
    public record WordDetail(UUID id, String hanzi, String pinyin, String meaningVi, String meaningEn,
                             List<LevelRef> levels, List<TopicRef> topics) {}
    public record LevelRef(UUID id, String name) {}
    public record TopicRef(UUID id, String name) {}
    public record Page(List<Word> items, int page, int size, long totalElements, long totalPages) {}
}

