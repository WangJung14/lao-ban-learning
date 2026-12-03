package com.laoban.media;

import com.laoban.media.domain.MediaAssetState;
import com.laoban.media.domain.MediaFormat;
import com.laoban.media.domain.MediaType;
import com.laoban.media.domain.MediaUploadStatus;
import org.junit.jupiter.api.Test;

import static com.laoban.media.domain.MediaUploadStatus.*;
import static org.assertj.core.api.Assertions.assertThat;

class MediaDomainRulesTest {

    @Test
    void typesMatchStorageFormatsAndOwners() {
        assertThat(MediaType.of(MediaFormat.MP3)).isEqualTo(MediaType.AUDIO);
        for (var image : new MediaFormat[]{MediaFormat.PNG, MediaFormat.JPEG, MediaFormat.WEBP}) {
            assertThat(MediaType.of(image)).isEqualTo(MediaType.IMAGE);
        }
        assertThat(MediaType.of(MediaFormat.HANZI_WRITER_JSON)).isEqualTo(MediaType.STROKE_DATA);
        assertThat(MediaType.AUDIO.supportsWord() && MediaType.AUDIO.supportsCharacter()).isTrue();
        assertThat(MediaType.IMAGE.supportsCharacter()).isFalse();
        assertThat(MediaType.STROKE_DATA.supportsWord()).isFalse();
    }

    @Test
    void uploadTransitionMatrix() {
        for (MediaUploadStatus from : MediaUploadStatus.values()) {
            for (MediaUploadStatus to : MediaUploadStatus.values()) {
                boolean allowed = (from == INITIATED && (to == UPLOADED || to == FAILED || to == EXPIRED))
                    || (from == UPLOADED && (to == COMPLETED || to == FAILED || to == EXPIRED));
                assertThat(from.canTransitionTo(to)).isEqualTo(allowed);
            }
            assertThat(from.terminal()).isEqualTo(from == COMPLETED || from == FAILED || from == EXPIRED);
        }
    }

    @Test
    void linkingRequiresQualityApprovalAndNoExplicitRestriction() {
        assertThat(MediaAssetState.pending().linkable()).isFalse();
        for (var state : MediaAssetState.Status.values()) {
            for (var review : MediaAssetState.Review.values()) {
                for (var rights : MediaAssetState.Rights.values()) {
                    boolean expected = state == MediaAssetState.Status.READY
                        && review == MediaAssetState.Review.APPROVED
                        && rights != MediaAssetState.Rights.RESTRICTED;
                    assertThat(new MediaAssetState(state, review, rights).linkable()).isEqualTo(expected);
                }
            }
        }
    }
}
