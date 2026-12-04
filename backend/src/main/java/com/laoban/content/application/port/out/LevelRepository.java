package com.laoban.content.application.port.out;

import com.laoban.content.application.model.ContentPage;
import com.laoban.content.domain.LevelDraft;

import java.util.Optional;
import java.util.UUID;

public interface LevelRepository {
    ContentPage<LevelDraft> list(UUID curriculumId, int page, int size);

    Optional<LevelDraft> findLevel(UUID levelId);

    Optional<LevelDraft> lockLevel(UUID levelId);

    boolean hasUnmanagedActiveRelease(UUID levelId);

    void insert(UUID levelId, UUID curriculumId, String code, LevelDraft.Details details);

    void createDraft(
            UUID levelId,
            UUID draftId,
            String version,
            LevelDraft.Details details,
            boolean copyPublished);

    void updateDraft(UUID draftId, LevelDraft.Details details);

    boolean hasReleaseHistory(UUID levelId);

    void archive(UUID levelId);
}
