package com.laoban.content.application.port.out;
import java.util.UUID;
import java.util.Optional;
import com.laoban.content.domain.Curriculum;
import com.laoban.content.application.model.ContentPage;
public interface CurriculumRepository {
    ContentPage<Curriculum> list(int page,int size);
    Optional<Curriculum> find(UUID id,boolean lock);
    void insert(UUID id,Curriculum.Details details);
    void update(UUID id,Curriculum.Details details);
    void archive(UUID id);
    boolean hasReleasedHistory(UUID id);
}
