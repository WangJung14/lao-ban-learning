package com.laoban.content.application.model;
import com.laoban.content.domain.*;
import java.util.*;
public record WordDraft(UUID id,UUID draftId,int revisionNo,String hanzi,String traditional,String pinyin,String meaningVi,
    String meaningEn,List<WordContent.PartOfSpeech> partOfSpeech,List<WordContent.Example> examples,String notes,List<UUID> topicIds,List<WordCharacterLink> characters){
    public static WordDraft of(UUID draft,WordRevision revision,List<UUID> topics,List<WordCharacterLink> characters){
        var c=revision.content();
        return new WordDraft(revision.wordId(),draft,revision.revisionNo(),c.hanzi(),c.traditional(),c.pinyin(),c.meaningVi(),
            c.meaningEn(),c.partOfSpeech(),c.examples(),c.notes(),List.copyOf(topics),List.copyOf(characters));
    }
    public WordContent content(){return new WordContent(hanzi,traditional,pinyin,meaningVi,meaningEn,partOfSpeech,examples,notes);}
}
