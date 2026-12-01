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
        this.reader=mapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
    }
    private String text(JsonNode node,String field){
        if(node==null||!node.isObject()||!node.path(field).isTextual())throw ContentException.invalid("Invalid "+field);
        return node.get(field).textValue();
    }
    @Override public ImportSubmission decode(byte[] payload){
        try{
            JsonNode root=reader.readTree(payload);
            if(root==null||!root.isObject())throw ContentException.invalid("Import envelope required");
            String schema=text(root,"schemaVersion"),mode=text(root,"mode");
            if(!"1.0".equals(schema)||!"CREATE_ONLY".equals(mode))throw ContentException.invalid("Unsupported schema version or import mode");
            UUID draft;
            try{draft=UUID.fromString(text(root,"draftId"));}catch(IllegalArgumentException e){throw ContentException.invalid("Invalid draftId");}
            JsonNode source=root.get("source");
            String name=ContentRules.required(text(source,"name"),150,"source.name");
            String license=ContentRules.required(text(source,"licenseReference"),500,"source.licenseReference");
            JsonNode items=root.get("items");
            if(items==null||!items.isArray()||items.isEmpty()||items.size()>1000)throw ContentException.invalid("Import requires 1–1000 items");
            List<String> raw=new ArrayList<>();items.forEach(item->raw.add(item.toString()));
            return new ImportSubmission(draft,schema,mode,name,license,raw);
        }catch(IOException e){throw ContentException.invalid("Malformed import JSON");}
    }
}
