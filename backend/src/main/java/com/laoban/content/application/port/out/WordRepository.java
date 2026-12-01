package com.laoban.content.application.port.out;
import com.laoban.content.application.model.*;
import com.laoban.content.domain.*;
import java.util.*;
public interface WordRepository {
    ContentPage<WordDraft> list(UUID draft,int page,int size);
    Optional<WordDraft> find(UUID draft,UUID word);
    boolean duplicate(UUID draft,WordContent content,UUID except);
    void createWord(UUID word);
    int append(UUID word,WordContent content,UUID actor);
    void attach(UUID draft,UUID word,int revision);
    void replaceTopics(UUID draft,UUID level,UUID word,List<UUID> topics);
    void remove(UUID draft,UUID word);
    void insertCharacterLinks(UUID word,int revision,List<WordCharacterLink> links);
    List<WordCharacterLink> characterLinks(UUID word,int revision);
}
