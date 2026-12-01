package com.laoban.content.application.port.in;
import com.laoban.content.domain.WordContent;
import com.laoban.content.application.model.*;
import java.util.*;
public interface VocabularyService {
    record CreateCheck(String errorCode,String errorMessage,boolean possibleDuplicate){}
    CreateCheck checkCreate(UUID draft,WordContent content,List<UUID> topics);
    ContentPage<WordDraft> list(UUID draft,int page,int size);
    WordDraft get(UUID draft,UUID id);
    WordDraft create(UUID actor,UUID draft,WordContent content,List<UUID> topics);
    WordDraft update(UUID actor,UUID draft,UUID id,int expected,WordContent content,List<UUID> topics);
    void remove(UUID actor,UUID draft,UUID id,int expected);
}
