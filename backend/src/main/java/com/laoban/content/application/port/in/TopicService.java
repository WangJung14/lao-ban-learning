package com.laoban.content.application.port.in;
import com.laoban.content.domain.TopicDraft;
import com.laoban.content.application.model.ContentPage;
import java.util.UUID;
public interface TopicService {
    ContentPage<TopicDraft> list(UUID level,UUID draft,int page,int size);
    TopicDraft get(UUID draft,UUID id);
    TopicDraft create(UUID actor,UUID level,UUID draft,TopicDraft.Details details);
    TopicDraft update(UUID actor,UUID draft,UUID id,long expected,TopicDraft.Details details);
    void archive(UUID actor,UUID draft,UUID id,long expected);
}
