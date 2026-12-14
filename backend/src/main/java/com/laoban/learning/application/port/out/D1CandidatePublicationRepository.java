package com.laoban.learning.application.port.out;

import com.laoban.learning.domain.D1CandidatePublication.Active;
import com.laoban.learning.domain.D1CandidatePublication.Event;
import com.laoban.learning.domain.D1CandidatePublication.Release;

import java.util.Optional;
import java.util.UUID;

public interface D1CandidatePublicationRepository {
    Active active(UUID levelId);

    Optional<Release> release(UUID id);

    void insertRelease(Release release);

    void insertEvent(Event event);

    Optional<Event> event(UUID id);
}
