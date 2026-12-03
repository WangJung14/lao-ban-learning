package com.laoban.media;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.media.domain.MediaException;
import com.laoban.media.domain.MediaFormat;
import com.laoban.media.infrastructure.validation.StrictMediaUploadCodec;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MediaUploadCodecTest {
    private final StrictMediaUploadCodec codec = new StrictMediaUploadCodec(new ObjectMapper());

    @Test
    void validatesPngAndRejectsWrongFormat() throws Exception {
        var out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2,2,BufferedImage.TYPE_INT_RGB),"png",out);
        codec.validate(MediaFormat.PNG,out.toByteArray());
        assertThatThrownBy(() -> codec.validate(MediaFormat.JPEG,out.toByteArray()))
            .isInstanceOf(MediaException.class);
        assertThatThrownBy(() -> codec.validate(MediaFormat.MP3,out.toByteArray()))
            .isInstanceOf(MediaException.class);
    }

    @Test
    void checksStrokeShapeAndTrailingJson() {
        byte[] valid = "{\"strokes\":[\"M 0 0 L 1 1\"],\"medians\":[[[0,0],[1,1]]]}"
            .getBytes(StandardCharsets.UTF_8);
        codec.validate(MediaFormat.HANZI_WRITER_JSON,valid);
        for (String bad : new String[]{"{}", "{\"strokes\":[\"M\"],\"medians\":[]}",
            new String(valid,StandardCharsets.UTF_8)+"{}"}) {
            assertThatThrownBy(() -> codec.validate(MediaFormat.HANZI_WRITER_JSON,bad.getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(MediaException.class);
        }
    }

    @Test
    void checksMpegFrameBoundaries() {
        // Structural MPEG1 Layer III, 128 kbps, 44100Hz, two 417-byte frames.
        byte[] frames = new byte[834];
        for (int offset : new int[]{0,417}) {
            frames[offset]=(byte)0xff;
            frames[offset+1]=(byte)0xfb;
            frames[offset+2]=(byte)0x90;
        }
        codec.validate(MediaFormat.MP3,frames);
        frames[417]=0;
        assertThatThrownBy(() -> codec.validate(MediaFormat.MP3,frames)).isInstanceOf(MediaException.class);
    }

    @Test
    void rejectsMalformedSvgPathCommandsAndNonFiniteCoordinates() {
        for (String path : new String[]{"M 0", "M 0 0 L 1", "M 0 0 L 1e999 0",
                "M 0 0 L 10001 1", "M 0 0 Z 2", "M 0 0, L 1 1", "M 0 0"}) {
            String document = "{\"strokes\":[\"" + path
                + "\"],\"medians\":[[[0,0],[1,1]]]}";
            assertThatThrownBy(() -> codec.validate(MediaFormat.HANZI_WRITER_JSON,
                document.getBytes(StandardCharsets.UTF_8))).isInstanceOf(MediaException.class);
        }
    }

    @Test
    void strokeUploadAndAssociationRequireBomFreeUtf8() {
        String document = "{\"strokes\":[\"M 0 0 L 1 1\"],\"medians\":[[[0,0],[1,1]]]}";
        byte[] valid = document.getBytes(StandardCharsets.UTF_8);
        codec.validate(MediaFormat.HANZI_WRITER_JSON, valid);
        org.assertj.core.api.Assertions.assertThat(codec.strokeCount(valid)).isEqualTo(1);
        for (byte[] invalid : new byte[][]{
                ("\uFEFF" + document).getBytes(StandardCharsets.UTF_8),
                document.getBytes(StandardCharsets.UTF_16LE),
                document.getBytes(StandardCharsets.UTF_16BE),
                new byte[]{(byte) 0xff, (byte) 0xfe}
        }) {
            assertThatThrownBy(() -> codec.validate(MediaFormat.HANZI_WRITER_JSON, invalid))
                .isInstanceOf(MediaException.class);
            assertThatThrownBy(() -> codec.strokeCount(invalid))
                .isInstanceOf(MediaException.class);
        }
    }
}
