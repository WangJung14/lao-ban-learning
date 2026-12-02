package com.laoban.media.application.model;

import java.util.UUID;

public record MediaCoverage(UUID levelId,UUID draftId,long totalWords,long wordsWithAudio,
    long wordsWithDefaultAudio,long wordsWithNativeDefault,long wordsWithTtsDefault,long wordsWithImages,
    long totalLinkedCharacters,long charactersWithStroke,long charactersWithAudio) {}
