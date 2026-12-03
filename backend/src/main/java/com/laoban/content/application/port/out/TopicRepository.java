package com.laoban.content.application.port.out;
import com.laoban.content.domain.TopicDraft;
import com.laoban.content.application.model.ContentPage;
import java.util.*;
public interface TopicRepository {
    ContentPage<TopicDraft> list(UUID draft,int page,int size);
    Optional<TopicDraft> find(UUID draft,UUID id);
    void insert(UUID id,UUID level,UUID draft,TopicDraft.Details details);
    void update(UUID draft,UUID id,TopicDraft.Details details);
    void archive(UUID draft,UUID id);
}
