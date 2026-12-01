package com.laoban.content.domain;
import java.util.UUID;
public record Curriculum(UUID id,String code,String name,String version,String description,boolean archived,long rowVersion,long levelCount){
    public record Details(String code,String name,String version,String description){
        public Details {
            code=ContentRules.code(code);name=ContentRules.required(name,150,"name");
            version=ContentRules.required(version,40,"version");description=ContentRules.optional(description,2000,"description");
        }
    }
    public void editable(boolean historicalRelease){
        if(archived||historicalRelease)throw ContentException.conflict("Curriculum is archived or has released content");
    }
}
