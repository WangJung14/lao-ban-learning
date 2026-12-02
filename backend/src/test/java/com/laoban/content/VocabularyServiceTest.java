package com.laoban.content;
import com.laoban.content.application.service.VocabularyServiceImpl;
import com.laoban.content.application.port.out.*;
import com.laoban.content.domain.*;
import com.laoban.audit.application.port.in.AuditService;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class VocabularyServiceTest {
    @Test void duplicateIsRejectedBeforeCreatingWordOrAudit(){
        var words=mock(WordRepository.class);var drafts=mock(DraftRepository.class);var topics=mock(TopicRepository.class);var audit=mock(AuditService.class);
        var service=new VocabularyServiceImpl(words,drafts,topics,audit, mock(com.laoban.content.application.port.out.RevisionMediaInheritance.class));
        UUID draft=UUID.randomUUID(),actor=UUID.randomUUID();
        var content=new WordContent("你好",null,"nǐ hǎo","Xin chào",null,null,null,null);
        when(drafts.find(draft,true)).thenReturn(Optional.of(new LevelDraft(UUID.randomUUID(),UUID.randomUUID(),"HSK1",draft,"HSK 1","",1,null,0,1,false)));
        when(words.duplicate(draft,content,null)).thenReturn(true);
        assertThatThrownBy(()->service.create(actor,draft,content,List.of())).isInstanceOf(ContentException.class);
        verify(audit).requireAdmin(actor);verify(words).duplicate(draft,content,null);verifyNoMoreInteractions(words,audit);
        verify(drafts,never()).bump(draft);
    }
}
