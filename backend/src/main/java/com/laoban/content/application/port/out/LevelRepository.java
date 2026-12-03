package com.laoban.content.application.port.out;
import java.util.UUID;
import java.util.Optional;
import com.laoban.content.domain.LevelDraft;
import com.laoban.content.application.model.ContentPage;
public interface LevelRepository {
    ContentPage<LevelDraft> list(UUID curriculumId,int page,int size);
    Optional<LevelDraft> findLevel(UUID levelId);
    Optional<LevelDraft> lockLevel(UUID levelId);
    void insert(UUID levelId,UUID curriculumId,String code,LevelDraft.Details details);
    void createDraft(UUID levelId,UUID draftId,String version,LevelDraft.Details details,boolean copyPublished);
    void updateDraft(UUID draftId,LevelDraft.Details details);
    boolean hasReleaseHistory(UUID levelId);
    void archive(UUID levelId);
}
