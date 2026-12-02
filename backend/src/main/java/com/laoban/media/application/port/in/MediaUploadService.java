package com.laoban.media.application.port.in;

import com.laoban.media.application.model.UploadView;
import java.io.InputStream;
import java.util.UUID;

public interface MediaUploadService {
    UploadView.Initialization initialize(UUID actor, UUID key, InputStream body, long length);
    UploadView get(UUID actor, UUID upload);
    UploadView stage(UUID actor, UUID upload, InputStream body, long length);
    UploadView complete(UUID actor, UUID upload);
}
