package com.laoban.audit.domain;
public class AuditException extends RuntimeException {
    public enum Kind { INVALID, NOT_FOUND, FORBIDDEN }
    private final Kind kind;
    public AuditException(Kind kind,String message){super(message);this.kind=kind;}
    public Kind kind(){return kind;}
}
