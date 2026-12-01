package com.laoban.content.application.port.in;
import com.laoban.content.application.model.*;
import java.util.*;
public interface RevisionService {
    record Change(Object before,Object after){}
    record Comparison(UUID wordId,int from,int to,Map<String,Change> changes){}
    ContentPage<RevisionView> history(UUID word,UUID draft,int page,int size);
    RevisionView get(UUID word,int revision,UUID draft);
    Comparison compare(UUID word,int from,int to);
    WordDraft restore(UUID actor,UUID draft,UUID word,int revision,int expected,String reason);
}
