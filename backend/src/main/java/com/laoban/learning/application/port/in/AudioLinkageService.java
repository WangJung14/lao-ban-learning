package com.laoban.learning.application.port.in;

import com.laoban.learning.application.model.AudioLinkageDtos.AudioLinkView;
import com.laoban.learning.application.model.AudioLinkageDtos.LinkTargetAudioCommand;

import java.util.List;
import java.util.UUID;

/** 09H.01 input port: audio asset eligibility and exact reading linkage. */
public interface AudioLinkageService {
    AudioLinkView linkTargetAudio(LinkTargetAudioCommand command);

    List<AudioLinkView> findLinks(UUID targetId, int targetRevisionNo);
}
