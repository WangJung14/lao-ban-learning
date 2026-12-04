package com.laoban.release.application.port.out;

import java.util.UUID;

public interface ReleaseSearchProjection {
    void build(UUID releaseId);
}
