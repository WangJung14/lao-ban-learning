package com.laoban.audit.infrastructure.web;
import com.laoban.audit.application.port.out.AuditCorrelation;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.*;
import java.util.UUID;
@Component
public class RequestAuditCorrelation implements AuditCorrelation {
    private static final String KEY=RequestAuditCorrelation.class.getName()+".id";
    @Override public UUID current(){
        if(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes){
            HttpServletRequest request=attributes.getRequest();
            if(request.getAttribute(KEY) instanceof UUID id)return id;
            UUID id=UUID.randomUUID();request.setAttribute(KEY,id);return id;
        }
        return null;
    }
}
