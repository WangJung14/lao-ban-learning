package com.laoban.audit.application.model;
import java.util.List;
public record AuditPage(List<AuditEntry> items,int page,int size,long totalElements,long totalPages){
    public static AuditPage of(List<AuditEntry> items,int page,int size,long total){return new AuditPage(List.copyOf(items),page,size,total,(total+size-1)/size);}
}
