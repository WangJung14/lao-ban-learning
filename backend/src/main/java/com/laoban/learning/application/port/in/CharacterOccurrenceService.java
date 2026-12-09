package com.laoban.learning.application.port.in;

import com.laoban.learning.application.model.CharacterOccurrenceDtos.CharacterOccurrenceView;
import com.laoban.learning.application.model.CharacterOccurrenceDtos.RecordWordOccurrencesCommand;

import java.util.List;
import java.util.UUID;

/** 09F.01 input port: ordered Han character occurrences and stroke eligibility. */
public interface CharacterOccurrenceService {
    List<CharacterOccurrenceView> recordWordOccurrences(RecordWordOccurrencesCommand command);

    List<CharacterOccurrenceView> findOccurrences(UUID wordId, int wordRevisionNo);
}
