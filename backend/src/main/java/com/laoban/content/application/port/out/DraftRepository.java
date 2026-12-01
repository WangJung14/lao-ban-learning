package com.laoban.content.application.port.out;
import java.util.UUID;
import java.util.Optional;
import com.laoban.content.domain.LevelDraft;
public interface DraftRepository {
    Optional<LevelDraft> find(UUID releaseId,boolean lock);
    void bump(UUID releaseId);
}
