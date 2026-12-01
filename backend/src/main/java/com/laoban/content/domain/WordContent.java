package com.laoban.content.domain;
import java.util.*;
public record WordContent(String hanzi,String traditional,String pinyin,String meaningVi,String meaningEn,
        List<PartOfSpeech> partOfSpeech,List<Example> examples,String notes){
    public enum PartOfSpeech { NOUN, VERB, ADJECTIVE, ADVERB, PRONOUN, NUMERAL, MEASURE_WORD, PREPOSITION, CONJUNCTION, PARTICLE, INTERJECTION, EXPRESSION, OTHER }
    public record Example(String hanzi,String pinyin,String meaningVi,String meaningEn){
        public Example {
            hanzi=ContentRules.required(hanzi,500,"example.hanzi");pinyin=ContentRules.required(pinyin,1000,"example.pinyin");
            meaningVi=ContentRules.required(meaningVi,1000,"example.meaningVi");meaningEn=ContentRules.optional(meaningEn,1000,"example.meaningEn");
        }
    }
    public WordContent {
        hanzi=ContentRules.required(hanzi,100,"hanzi");traditional=ContentRules.optional(traditional,100,"traditional");
        pinyin=ContentRules.required(pinyin,300,"pinyin");meaningVi=ContentRules.required(meaningVi,2000,"meaningVi");
        meaningEn=ContentRules.optional(meaningEn,2000,"meaningEn");notes=ContentRules.optional(notes,2000,"notes");
        if(!hanzi.codePoints().anyMatch(cp->Character.UnicodeScript.of(cp)==Character.UnicodeScript.HAN))throw ContentException.invalid("Hanzi must contain a Han character");
        if(com.laoban.catalog.domain.SearchNormalizer.pinyin(pinyin).isBlank())throw ContentException.invalid("Invalid pinyin");
        if(partOfSpeech!=null&&(partOfSpeech.size()>10||partOfSpeech.stream().anyMatch(Objects::isNull)))throw ContentException.invalid("Invalid part of speech");
        if(examples!=null&&(examples.size()>20||examples.stream().anyMatch(Objects::isNull)))throw ContentException.invalid("Invalid examples");
        partOfSpeech=partOfSpeech==null?List.of():List.copyOf(new LinkedHashSet<>(partOfSpeech));
        examples=examples==null?List.of():List.copyOf(examples);
    }
    public record DuplicateKey(String hanzi,String pinyin,String meaningVi) {}
    public DuplicateKey duplicateKey(){
        return new DuplicateKey(hanzi,pinyin.toLowerCase(Locale.ROOT).replaceAll("\\s+",""),meaningVi.toLowerCase(Locale.ROOT));
    }
}
