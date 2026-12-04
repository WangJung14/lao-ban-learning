package com.laoban.release.application.port.out;

import com.laoban.release.domain.ReleaseCommands.*;
import com.laoban.release.domain.ReleaseValidation.*;
import java.util.UUID;
import java.util.Optional;

public interface ReleaseCommandRepository {
    boolean lockLevel(UUID level);
    boolean lockRelease(UUID level, UUID release);
    Optional<UUID> active(UUID level);
    Optional<AdminRelease> get(UUID release);
    Page list(UUID level,int page,int size);
    Optional<Draft> historic(UUID level,UUID release);
    void label(UUID release,String version);
    void lockAssets(UUID release);
    Decision appendRights(UUID actor,UUID release,TextRights request);
    void seal(UUID actor,UUID release,Report report);
    void switchActive(UUID level,UUID prior,UUID target);
}
