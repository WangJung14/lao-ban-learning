package com.laoban.content.application.port.in;
import com.laoban.content.domain.*;
import com.laoban.content.application.model.*;
import java.util.*;
public interface CharacterService {
    record Link(UUID characterId,int position,String reading){}
    ContentPage<CharacterRevision> list(int page,int size);
    CharacterRevision get(UUID id);
    CharacterRevision create(UUID actor,String hanzi,CharacterContent content);
    CharacterRevision update(UUID actor,UUID id,int expected,CharacterContent content);
    WordDraft link(UUID actor,UUID draft,UUID word,int expected,List<Link> links);
}
