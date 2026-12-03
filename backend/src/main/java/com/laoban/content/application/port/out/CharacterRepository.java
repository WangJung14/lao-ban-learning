package com.laoban.content.application.port.out;
import com.laoban.content.domain.*;
import com.laoban.content.application.model.ContentPage;
import java.util.*;
public interface CharacterRepository {
    ContentPage<CharacterRevision> list(int page,int size);
    List<CharacterRevision> lookup(List<String> hanzi);
    Optional<CharacterRevision> latest(UUID id,boolean lock);
    Optional<CharacterRevision> revision(UUID id, int revisionNo);
    void insert(UUID id,String hanzi);
    void append(UUID id,int revision,CharacterContent content,UUID actor);
}
