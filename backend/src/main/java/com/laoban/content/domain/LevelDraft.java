package com.laoban.content.domain;
import java.util.UUID;
public record LevelDraft(UUID id,UUID curriculumId,String code,UUID draftId,String name,String description,int sortOrder,Integer targetVocabularyCount,long actualVocabularyCount,long rowVersion,boolean archived){
    public record Details(String name,String description,int sortOrder,Integer targetVocabularyCount){
        public Details{
            name=ContentRules.required(name,150,"name");description=ContentRules.optional(description,2000,"description");
            if(sortOrder<0||targetVocabularyCount!=null&&(targetVocabularyCount<0||targetVocabularyCount>100000))throw ContentException.invalid("Invalid level counts or order");
        }
    }
}
