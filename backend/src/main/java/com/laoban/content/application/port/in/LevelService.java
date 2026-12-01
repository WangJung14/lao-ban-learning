package com.laoban.content.application.port.in;
import java.util.UUID;
import com.laoban.content.domain.LevelDraft;
import com.laoban.content.application.model.ContentPage;
public interface LevelService {
    ContentPage<LevelDraft> list(UUID curriculumId,int page,int size);
    LevelDraft get(UUID id);
    LevelDraft create(UUID actor,UUID curriculumId,String code,LevelDraft.Details details);
    LevelDraft draft(UUID actor,UUID id,String version);
    LevelDraft update(UUID actor,UUID id,UUID draftId,long expected,LevelDraft.Details details);
    void archive(UUID actor,UUID id,UUID draftId,long expected);
}
