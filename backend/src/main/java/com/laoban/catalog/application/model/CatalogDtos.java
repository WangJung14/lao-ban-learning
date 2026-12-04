package com.laoban.catalog.application.model;

import java.util.List;
import java.util.UUID;

public final class CatalogDtos {
    private CatalogDtos() {}

    public record ReleaseCounts(
            long words,
            long characters,
            long links,
            long wordsWithDefaultAudio,
            long charactersWithStroke) {}

    public record PublicRelease(
            UUID id,
            UUID levelId,
            String version,
            String contentDigest,
            int schemaVersion,
            ReleaseCounts counts) {}

    public record Level(
            UUID id,
            String name,
            String description,
            UUID curriculumId,
            long wordCount,
            String publishedVersion,
            UUID releaseId) {}

    public record Topic(UUID id, UUID levelId, String name, long wordCount, UUID releaseId) {}

    public record Word(
            UUID id,
            String hanzi,
            String pinyin,
            String meaningVi,
            UUID levelId,
            String levelName,
            UUID releaseId,
            String releaseVersion,
            int revisionNo) {}

    public record WordDetail(
            UUID id,
            String hanzi,
            String pinyin,
            String meaningVi,
            String meaningEn,
            List<LevelRef> levels,
            List<TopicRef> topics,
            UUID releaseId,
            String releaseVersion,
            int revisionNo,
            String traditional,
            String notes,
            List<String> partOfSpeech,
            List<Example> examples,
            List<WordCharacterLink> characters,
            List<MediaDescriptor> audio,
            List<MediaDescriptor> images) {}

    public record LevelRef(UUID id, String name) {}

    public record TopicRef(UUID id, String name) {}

    public record Page(List<Word> items, int page, int size, long totalElements, long totalPages) {}

    public record Example(
            int position, String hanzi, String pinyin, String meaningVi, String meaningEn) {}

    public record WordCharacterLink(
            int position,
            UUID characterId,
            int characterRevisionNo,
            String hanzi,
            String reading,
            String meaningVi) {}

    public record Reading(String pinyin, String meaningVi) {}

    public record MediaDescriptor(
            UUID assetId,
            String format,
            String sha256,
            long sizeBytes,
            String sourceType,
            String url,
            String reading,
            String locale,
            boolean isDefault,
            Integer position,
            String altText,
            String strokeVersion) {}

    public record CharacterSummary(
            UUID id,
            UUID releaseId,
            String releaseVersion,
            int revisionNo,
            UUID levelId,
            String hanzi,
            String traditional,
            List<Reading> readings,
            String meaningVi,
            Integer strokeCount,
            String radical) {}

    public record CharacterDetail(
            UUID id,
            UUID releaseId,
            String releaseVersion,
            int revisionNo,
            UUID levelId,
            String hanzi,
            String traditional,
            List<Reading> readings,
            String meaningVi,
            Integer strokeCount,
            String radical,
            String notes,
            List<MediaDescriptor> audio,
            List<MediaDescriptor> strokeData) {}

    public record Occurrence(int position, String reading, int characterRevisionNo) {}

    public record RelatedWord(
            UUID id,
            String hanzi,
            String pinyin,
            String meaningVi,
            UUID levelId,
            String levelName,
            UUID releaseId,
            String releaseVersion,
            int revisionNo,
            List<Occurrence> occurrences) {}

    public record SearchItem(
            String type,
            UUID id,
            UUID releaseId,
            String releaseVersion,
            int revisionNo,
            UUID levelId,
            String hanzi,
            String traditional,
            List<String> pinyin,
            String meaningVi,
            String matchType) {}

    public record ResultPage<T>(
            List<T> items, int page, int size, long totalElements, long totalPages) {
        public static <T> ResultPage<T> of(List<T> items, int page, int size, long total) {
            return new ResultPage<>(
                    List.copyOf(items), page, size, total, (total + size - 1) / size);
        }
    }
}
