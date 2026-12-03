package com.laoban.ingestion.domain;
public class ImportRowException extends RuntimeException {
    private final ImportDiagnostic diagnostic;
    public ImportRowException(String field,String code,String message){super(message);diagnostic=new ImportDiagnostic(field,code,message);}
    public ImportDiagnostic diagnostic(){return diagnostic;}
}
