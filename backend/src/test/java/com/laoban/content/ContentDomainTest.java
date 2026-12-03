package com.laoban.content;
import com.laoban.content.domain.*;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
class ContentDomainTest {
    WordContent word(String hanzi,String pinyin,String meaning){return new WordContent(hanzi,null,pinyin,meaning,null,null,null,null);}
    @Test void vocabularyPreservesTonesAndNormalizesUnicode(){
        var a=word("学习","xué xí","Ho\u0323c tập");
        var b=word("学习","xuéxí","Học tập");
        assertThat(a.duplicateKey()).isEqualTo(b.duplicateKey());
        assertThat(word("行","xíng","Đi").duplicateKey()).isNotEqualTo(word("行","háng","Đi").duplicateKey());
        assertThatThrownBy(()->word("abc","abc","Demo")).isInstanceOf(ContentException.class);
        assertThatThrownBy(()->word("学","\u0301","Demo")).isInstanceOf(ContentException.class);
    }
    @Test void characterSupportsMultipleReadingsAndRejectsInvalidStrokeCount(){
        var readings=List.of(new CharacterContent.Reading("xíng","Đi"),new CharacterContent.Reading("háng","Hàng"));
        assertThat(new CharacterContent(null,readings,6,null,"Đi; hàng",null).readings()).hasSize(2);
        assertThatThrownBy(()->CharacterContent.singleHan("学习")).isInstanceOf(ContentException.class);
        assertThatThrownBy(()->new CharacterContent(null,readings,0,null,"Đi",null)).isInstanceOf(ContentException.class);
        assertThatThrownBy(()->new CharacterContent(null,List.of(),6,null,"Đi",null)).isInstanceOf(ContentException.class);
    }
}
