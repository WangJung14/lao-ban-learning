package com.laoban.release.api;

import com.laoban.release.domain.ReleaseException;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ReleaseExceptionHandler {
    @ExceptionHandler(ReleaseException.class)
    ProblemDetail handle(ReleaseException e) {
        HttpStatus status =
                switch (e.kind()) {
                    case INVALID -> HttpStatus.BAD_REQUEST;
                    case NOT_FOUND -> HttpStatus.NOT_FOUND;
                    case CONFLICT -> HttpStatus.CONFLICT;
                    case BLOCKED -> HttpStatus.UNPROCESSABLE_ENTITY;
                    case UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
                };
        var result = ProblemDetail.forStatusAndDetail(status, e.getMessage());
        result.setProperty("code", "RELEASE_" + e.kind().name());
        return result;
    }
}
