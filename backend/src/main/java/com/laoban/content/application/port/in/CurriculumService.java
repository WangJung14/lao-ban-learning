package com.laoban.content.application.port.in;
import java.util.UUID;
import com.laoban.content.domain.Curriculum;
import com.laoban.content.application.model.ContentPage;
public interface CurriculumService {
    ContentPage<Curriculum> list(int page,int size);
    Curriculum get(UUID id);
    Curriculum create(UUID actor,Curriculum.Details details);
    Curriculum update(UUID actor,UUID id,long expected,Curriculum.Details details);
    void archive(UUID actor,UUID id,long expected);
}
