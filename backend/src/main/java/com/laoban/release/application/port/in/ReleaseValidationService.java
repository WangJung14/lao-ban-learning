package com.laoban.release.application.port.in;

import com.laoban.release.domain.ReleaseValidation.Request;
import com.laoban.release.domain.ReleaseValidation.Report;
import java.util.UUID;

public interface ReleaseValidationService {
    Report validate(UUID actor, UUID level, Request request);
}
