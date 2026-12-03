package com.laoban.content.domain;
import java.util.UUID;
public record TopicDraft(UUID id,UUID levelId,UUID draftId,String code,String name,String nameZh,String description,int sortOrder,boolean archived,long rowVersion,long wordCount){
    public record Details(String code,String name,String nameZh,String description,int sortOrder){
        public Details{
            code=ContentRules.code(code);name=ContentRules.required(name,150,"name");nameZh=ContentRules.optional(nameZh,150,"nameZh");
            description=ContentRules.optional(description,2000,"description");if(sortOrder<0)throw ContentException.invalid("Invalid sort order");
        }
    }
}
