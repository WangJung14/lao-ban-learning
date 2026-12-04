package com.laoban.catalog.api;

import com.laoban.catalog.domain.CatalogException;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class CatalogExceptionHandler {
    @ExceptionHandler(CatalogException.class)
    ProblemDetail handle(CatalogException exception) {
        HttpStatus status =
                switch (exception.kind()) {
                    case INVALID -> HttpStatus.BAD_REQUEST;
                    case NOT_FOUND -> HttpStatus.NOT_FOUND;
                    case UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
                };
        var result = ProblemDetail.forStatusAndDetail(status, exception.getMessage());
        // Preserve the existing public API error code contract.
        result.setProperty("code", "RELEASE_" + exception.kind().name());
        return result;
    }
}
