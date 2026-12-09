package com.laoban.catalog.domain;

import java.util.UUID;

public record CatalogSearch(
        String keyword, UUID levelId, UUID topicId, int page, int size, UUID releaseId) {
    public CatalogSearch(String keyword, UUID levelId, UUID topicId, int page, int size) {
        this(keyword, levelId, topicId, page, size, null);
    }

    public CatalogSearch {
        if (keyword == null
                || keyword.length() > 100
                || page < 0
                || page > 10000
                || size < 1
                || size > 100
                || keyword.codePoints().anyMatch(Character::isISOControl)
                || (!keyword.isBlank() && SearchNormalizer.normalize(keyword).isBlank()))
            throw new IllegalArgumentException("Invalid pagination or keyword");
        keyword = keyword.strip();
    }

    public String normalizedKeyword() {
        return SearchNormalizer.normalize(keyword);
    }

    public String normalizedPinyin() {
        return SearchNormalizer.pinyin(keyword);
    }
}
