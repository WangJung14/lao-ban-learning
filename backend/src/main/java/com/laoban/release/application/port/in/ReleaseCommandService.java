package com.laoban.release.application.port.in;

import com.laoban.release.domain.ReleaseCommands.*;

import java.util.UUID;

public interface ReleaseCommandService {
    AdminRelease label(UUID actor, UUID release, VersionLabel request);

    Decision rights(UUID actor, UUID release, TextRights request);

    Result publish(UUID actor, UUID level, Publish request);

    Result rollback(UUID actor, UUID level, Rollback request);

    AdminRelease get(UUID actor, UUID release);

    Page list(UUID actor, UUID level, int page, int size);
}
