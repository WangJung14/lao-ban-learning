package com.laoban.ingestion.infrastructure.json;
import com.laoban.ingestion.application.port.out.ImportPayloadCodec;
import com.laoban.ingestion.application.model.ImportSubmission;
import com.laoban.content.domain.*;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.core.JsonParser;
import org.springframework.stereotype.Component;
import java.io.IOException;
import java.util.*;
@Component
public class JacksonImportPayloadCodec implements ImportPayloadCodec {
    private final ObjectReader reader;
    public JacksonImportPayloadCodec(ObjectMapper mapper){
        this.reader=mapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
    }
    private String text(JsonNode node,String field){
        if(node==null||!node.isObject()||!node.path(field).isTextual())throw ContentException.invalid("Invalid "+field);
        return node.get(field).textValue();
    }
    @Override public ImportSubmission decode(byte[] payload){
        try{
            JsonNode root=reader.readTree(payload);
            if(root==null||!root.isObject())throw ContentException.invalid("Import envelope required");
            validateNode(root,0);
            fields(root,Set.of("schemaVersion","mode","draftId","source","items"));
            String schema=text(root,"schemaVersion"),mode=text(root,"mode");
            if(!"1.0".equals(schema)||!"CREATE_ONLY".equals(mode))throw ContentException.invalid("Unsupported schema version or import mode");
            UUID draft;
            try{draft=UUID.fromString(text(root,"draftId"));}catch(IllegalArgumentException e){throw ContentException.invalid("Invalid draftId");}
            JsonNode source=root.get("source");
            if(source==null||!source.isObject())throw ContentException.invalid("Source object required");
            fields(source,Set.of("name","licenseReference"));
            String name=ContentRules.required(text(source,"name"),150,"source.name");
            String license=ContentRules.required(text(source,"licenseReference"),500,"source.licenseReference");
            JsonNode items=root.get("items");
            if(items==null||!items.isArray()||items.isEmpty()||items.size()>1000)throw ContentException.invalid("Import requires 1–1000 items");
            List<String> raw=new ArrayList<>();items.forEach(item->raw.add(item.toString()));
            return new ImportSubmission(draft,schema,mode,name,license,raw);
        }catch(IOException|IllegalArgumentException e){throw ContentException.invalid("Malformed import JSON");}
    }
    private void fields(JsonNode node,Set<String> allowed){
        var names=node.fieldNames();while(names.hasNext())if(!allowed.contains(names.next()))throw ContentException.invalid("Unknown import envelope field");
    }
    // Reject JSON text that PostgreSQL jsonb cannot store, before any staging write.
    private void validateNode(JsonNode node,int depth){
        if(depth>32)throw ContentException.invalid("Import JSON nesting exceeds limit");
        if(node.isTextual())validateString(node.textValue());
        if(node.isNumber()){
            var number=node.decimalValue();
            if(number.precision()>1000||Math.abs((long)number.scale())>1000)throw ContentException.invalid("JSON number exceeds limit");
        }
        if(node.isObject()){
            var entries=node.fields();while(entries.hasNext()){var entry=entries.next();validateString(entry.getKey());validateNode(entry.getValue(),depth+1);}
        }else if(node.isArray())for(var item:node)validateNode(item,depth+1);
    }
    private void validateString(String value){
        if(value.codePoints().anyMatch(cp->cp==0||(cp>=0xD800&&cp<=0xDFFF)))throw ContentException.invalid("Invalid Unicode in import JSON");
    }
}
