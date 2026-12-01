package com.laoban.content.domain;
import java.util.UUID;
public record CharacterRevision(UUID id,int revisionNo,String hanzi,String traditional,
        java.util.List<CharacterContent.Reading> readings,Integer strokeCount,String radical,String meaningVi,String notes){
    public CharacterContent content(){return new CharacterContent(traditional,readings,strokeCount,radical,meaningVi,notes);}
}
