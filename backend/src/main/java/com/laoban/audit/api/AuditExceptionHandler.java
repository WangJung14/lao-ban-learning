package com.laoban.audit.api;
import com.laoban.audit.domain.AuditException;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
@RestControllerAdvice
public class AuditExceptionHandler {
    @ExceptionHandler(AuditException.class)
    ProblemDetail handle(AuditException e){
        HttpStatus status=switch(e.kind()){case INVALID->HttpStatus.BAD_REQUEST;case NOT_FOUND->HttpStatus.NOT_FOUND;case FORBIDDEN->HttpStatus.FORBIDDEN;};
        var result=ProblemDetail.forStatusAndDetail(status,e.getMessage());result.setProperty("code","AUDIT_"+e.kind().name());return result;
    }
}
