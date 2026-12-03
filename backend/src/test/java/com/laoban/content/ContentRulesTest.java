package com.laoban.content;
import com.laoban.content.domain.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
class ContentRulesTest {
    @Test void validatesAndNormalizesCurriculum(){
        var details=new Curriculum.Details("hsk"," HSK ","3.0"," ");
        assertThat(details.code()).isEqualTo("HSK");assertThat(details.name()).isEqualTo("HSK");assertThat(details.description()).isEmpty();
        assertThatThrownBy(()->new Curriculum.Details("!", "HSK","3","")).isInstanceOf(ContentException.class);
        assertThatThrownBy(()->ContentRules.version(2,1)).isInstanceOf(ContentException.class);
    }
}
