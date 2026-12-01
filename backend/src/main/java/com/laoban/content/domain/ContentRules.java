package com.laoban.content.domain;
import java.text.Normalizer;
import java.util.Locale;
public final class ContentRules {
    private ContentRules(){}
    public static String required(String value,int max,String field){
        if(value==null||value.isBlank())throw ContentException.invalid(field+" is required");
        String normalized=Normalizer.normalize(value.strip(),Normalizer.Form.NFC);
        if(normalized.length()>max||normalized.codePoints().anyMatch(cp->Character.isISOControl(cp)||(cp>=0xD800&&cp<=0xDFFF)))throw ContentException.invalid("Invalid "+field);
        return normalized;
    }
    public static String optional(String value,int max,String field){
        return value==null||value.isBlank()?"":required(value,max,field);
    }
    public static String code(String value){
        String code=required(value,32,"code").toUpperCase(Locale.ROOT);
        if(!code.matches("[A-Z0-9_]{2,32}"))throw ContentException.invalid("Invalid code");
        return code;
    }
    public static void page(int page,int size){
        if(page<0||page>10000||size<1||size>100)throw ContentException.invalid("Invalid pagination");
    }
    public static void version(long actual,long expected){
        if(actual!=expected)throw ContentException.conflict("Stale row version");
    }
}
