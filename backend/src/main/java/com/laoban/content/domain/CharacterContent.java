package com.laoban.content.domain;
import java.util.*;
public record CharacterContent(String traditional,List<Reading> readings,Integer strokeCount,String radical,String meaningVi,String notes){
    public record Reading(String pinyin,String meaningVi){
        public Reading{pinyin=ContentRules.required(pinyin,100,"reading.pinyin");meaningVi=ContentRules.required(meaningVi,500,"reading.meaningVi");}
    }
    public CharacterContent{
        traditional=ContentRules.optional(traditional,8,"traditional");
        if(!traditional.isEmpty())singleHan(traditional);
        if(readings==null||readings.isEmpty()||readings.size()>20||readings.stream().anyMatch(Objects::isNull))throw ContentException.invalid("Readings required");
        var distinct = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        if (readings.stream().anyMatch(reading -> !distinct.add(reading.pinyin()))) {
            throw ContentException.invalid("Duplicate character reading");
        }
        readings=List.copyOf(readings);
        if(strokeCount!=null&&(strokeCount<1||strokeCount>64))throw ContentException.invalid("Invalid stroke count");
        radical=ContentRules.optional(radical,16,"radical");meaningVi=ContentRules.required(meaningVi,1000,"meaningVi");notes=ContentRules.optional(notes,2000,"notes");
    }
    public static String singleHan(String value){
        String hanzi=ContentRules.required(value,8,"hanzi");
        if(hanzi.codePointCount(0,hanzi.length())!=1||Character.UnicodeScript.of(hanzi.codePointAt(0))!=Character.UnicodeScript.HAN)throw ContentException.invalid("Exactly one Han character required");
        return hanzi;
    }
}
