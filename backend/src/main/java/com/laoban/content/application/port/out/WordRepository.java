package com.laoban.content.application.port.out;
import com.laoban.content.application.model.*;
import com.laoban.content.domain.*;
import java.util.*;
public interface WordRepository {
    ContentPage<WordDraft> list(UUID draft,int page,int size);
    Optional<WordDraft> find(UUID draft,UUID word);
    boolean duplicate(UUID draft,WordContent content,UUID except);
    boolean similar(UUID draft,String hanzi);
    void createWord(UUID word);
    int append(UUID word,WordContent content,UUID actor);
    void attach(UUID draft,UUID word,int revision);
    void replaceTopics(UUID draft,UUID level,UUID word,List<UUID> topics);
    void remove(UUID draft,UUID word);
    void insertCharacterLinks(UUID word,int revision,List<WordCharacterLink> links);
    List<WordCharacterLink> characterLinks(UUID word,int revision);
    Map<Integer,List<WordCharacterLink>> characterLinks(UUID word,List<Integer> revisions);
    Optional<Integer> currentRevision(UUID draft,UUID word);
    Optional<WordRevision> revision(UUID word,int revision);
    ContentPage<WordRevision> history(UUID word,int page,int size);
    boolean exists(UUID word);
    boolean published(UUID word,int revision);
    Set<Integer> publishedRevisions(UUID word,List<Integer> revisions);
}
