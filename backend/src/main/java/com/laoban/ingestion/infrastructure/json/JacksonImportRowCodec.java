package com.laoban.ingestion.infrastructure.json;
import com.fasterxml.jackson.databind.*;
import com.laoban.content.domain.*;
import com.laoban.ingestion.domain.ImportRowException;
import com.laoban.ingestion.domain.SourceIdentity;
import com.laoban.ingestion.application.model.ImportRow;
import com.laoban.ingestion.application.port.out.ImportRowCodec;
import org.springframework.stereotype.Component;
import java.util.*;
import java.io.IOException;
@Component
public class JacksonImportRowCodec implements ImportRowCodec {
    private final ObjectMapper json;
    private static final Set<String> FIELDS=Set.of("hanzi","traditional","pinyin","meaning_vi","meaning_en","partOfSpeech","examples","notes","topicIds","sourceId");
    private static final Set<String> EXAMPLE_FIELDS=Set.of("hanzi","pinyin","meaning_vi","meaning_en");
    public JacksonImportRowCodec(ObjectMapper json){this.json=json;}
    private void object(JsonNode n,Set<String> fields,String field){
        if(n==null||!n.isObject())throw error(field,"INVALID_TYPE","Object required");
        var names=n.fieldNames();while(names.hasNext())if(!fields.contains(names.next()))throw error(field,"UNKNOWN_FIELD","Unsupported field");
    }
    private String text(JsonNode n,String key,boolean required){
        JsonNode value=n.get(key);
        if(value==null||value.isNull()){
            if(required)throw error(key,"REQUIRED_FIELD","Required field missing");return null;
        }
        if(!value.isTextual())throw error(key,"INVALID_TYPE","String required");
        if(required&&value.textValue().isBlank())throw error(key,"REQUIRED_FIELD","Required field is blank");
        return value.textValue();
    }
    private List<JsonNode> array(JsonNode n,String key,int limit){
        var value=n.get(key);if(value==null||value.isNull())return List.of();
        if(!value.isArray()||value.size()>limit)throw error(key,"INVALID_ARRAY","Invalid array or too many entries");
        List<JsonNode> result=new ArrayList<>();value.forEach(result::add);return result;
    }
    private ImportRowException error(String field,String code,String message){return new ImportRowException(field,code,message);}
    @Override public ImportRow decode(String raw){
        try{
            JsonNode n=json.readTree(raw);object(n,FIELDS,"item");
            List<WordContent.PartOfSpeech> parts=new ArrayList<>();
            for(var p:array(n,"partOfSpeech",10)){
                if(!p.isTextual())throw error("partOfSpeech","INVALID_TYPE","Part of speech must be a string");
                try{parts.add(WordContent.PartOfSpeech.valueOf(p.textValue()));}
                catch(IllegalArgumentException e){throw error("partOfSpeech","INVALID_VALUE","Unsupported part of speech");}
            }
            List<WordContent.Example> examples=new ArrayList<>();
            for(var e:array(n,"examples",20)){
                object(e,EXAMPLE_FIELDS,"examples");
                examples.add(new WordContent.Example(text(e,"hanzi",true),text(e,"pinyin",true),text(e,"meaning_vi",true),text(e,"meaning_en",false)));
            }
            List<UUID> topics=new ArrayList<>();
            for(var t:array(n,"topicIds",50)){
                if(!t.isTextual())throw error("topicIds","INVALID_TYPE","UUID string required");
                try{topics.add(UUID.fromString(t.textValue()));}
                catch(IllegalArgumentException e){throw error("topicIds","INVALID_UUID","Invalid topic UUID");}
            }
            String sourceId = null;
            if (n.has("sourceId")) {
                sourceId = text(n, "sourceId", true);
                if (!SourceIdentity.validId(sourceId)) {
                    throw error("sourceId", "INVALID_SOURCE_ID", "Invalid source ID");
                }
            }
            return new ImportRow(new WordContent(text(n,"hanzi",true),text(n,"traditional",false),text(n,"pinyin",true),
                text(n,"meaning_vi",true),text(n,"meaning_en",false),parts,examples,text(n,"notes",false)),topics,sourceId);
        }catch(IOException e){throw error("item","INVALID_JSON","Invalid JSON row");}
        catch(ContentException e){throw error("item","INVALID_WORD",e.getMessage());}
    }
}
