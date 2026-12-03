package com.laoban.media.application.port.out;

import com.laoban.media.domain.MediaDeclaration;
import com.laoban.media.domain.MediaFormat;

public interface MediaUploadCodec {
    MediaDeclaration decode(byte[] json);
    void validate(MediaFormat format, byte[] bytes);
    int strokeCount(byte[] bytes);
}
