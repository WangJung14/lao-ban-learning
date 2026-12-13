package com.laoban.learning.infrastructure.json;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;

class D1ClosureTest {
    private final ObjectMapper json=new ObjectMapper();

    private ObjectNode definitions(){
        var c=json.createObjectNode();
        c.putObject("dependency");
        for(String k:new String[]{"targets","readings","rubrics","templates","cards","policies","compatibility"})
            c.putArray(k);
        return c;
    }

    @Test
    void missingTargetAndOccurrenceAreReportedFromCatalog(){
        var c=definitions();
        var ctx=json.createObjectNode();
        ctx.putObject("dependency");
        ctx.putArray("words").addObject().put("id","w").put("revision",1).put("hanzi","你");
        ctx.putArray("occurrences");ctx.putArray("assets");ctx.putArray("attestations");
        var issues=new D1Closure.Issues();
        D1Closure.validate(c,ctx,issues);
        var result=json.createObjectNode();issues.attach(result);
        assertThat(result.path("totalIssues").asLong()).isEqualTo(2);
        assertThat(result.path("issues").toString()).contains("TARGET_MISSING","CONTEXT_CLOSURE");
        assertThat(result.path("truncated").asBoolean()).isFalse();
    }

    @Test
    void reportCapPreservesTotalAndTruncation(){
        var issues=new D1Closure.Issues();
        for(int i=0;i<103;i++)issues.add("TEST","item"+i,"Synthetic");
        var result=json.createObjectNode();issues.attach(result);
        assertThat(result.path("issues").size()).isEqualTo(100);
        assertThat(result.path("totalIssues").asLong()).isEqualTo(103);
        assertThat(result.path("truncated").asBoolean()).isTrue();
    }
}
