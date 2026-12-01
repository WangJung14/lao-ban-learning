package com.laoban.content.domain;
public class ContentException extends RuntimeException {
    public enum Kind { INVALID, NOT_FOUND, CONFLICT, FORBIDDEN }
    private final Kind kind;
    public ContentException(Kind kind,String message){super(message);this.kind=kind;}
    public Kind kind(){return kind;}
    public static ContentException invalid(String message){return new ContentException(Kind.INVALID,message);}
    public static ContentException missing(String message){return new ContentException(Kind.NOT_FOUND,message);}
    public static ContentException conflict(String message){return new ContentException(Kind.CONFLICT,message);}
}
