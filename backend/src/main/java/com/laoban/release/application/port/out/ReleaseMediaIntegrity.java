package com.laoban.release.application.port.out;

import com.laoban.release.domain.ReleaseValidation.Asset;

public interface ReleaseMediaIntegrity {
    boolean verify(Asset asset);
}
