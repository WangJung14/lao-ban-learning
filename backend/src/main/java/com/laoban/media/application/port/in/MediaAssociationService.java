package com.laoban.media.application.port.in;

import com.laoban.media.application.model.RevisionMediaView;
import com.laoban.media.application.model.RevisionMediaView.*;
import com.laoban.media.application.model.MediaCoverage;
import java.util.List;
import java.util.UUID;

public interface MediaAssociationService {
    RevisionMediaView wordAudio(UUID actor,UUID draft,UUID word,int expected,List<Audio> items);
    RevisionMediaView wordImages(UUID actor,UUID draft,UUID word,int expected,List<Image> items);
    RevisionMediaView characterAudio(UUID actor,UUID character,int expected,List<Audio> items);
    RevisionMediaView characterStroke(UUID actor,UUID character,int expected,List<Stroke> items);
    MediaCoverage coverage(UUID actor,UUID level,UUID draft);
}
