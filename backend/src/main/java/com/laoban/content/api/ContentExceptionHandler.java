package com.laoban.content.api;
import com.laoban.content.domain.ContentException;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
@RestControllerAdvice
public class ContentExceptionHandler {
    @ExceptionHandler(ContentException.class)
    ProblemDetail handle(ContentException e){
        HttpStatus status=switch(e.kind()){case INVALID->HttpStatus.BAD_REQUEST;case NOT_FOUND->HttpStatus.NOT_FOUND;case CONFLICT->HttpStatus.CONFLICT;case FORBIDDEN->HttpStatus.FORBIDDEN;};
        var problem=ProblemDetail.forStatusAndDetail(status,e.getMessage());problem.setProperty("code","CONTENT_"+e.kind().name());return problem;
    }
}
