package com.laoban.learning.api;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;

import java.util.UUID;

record D1Problem(String code, String message, UUID correlationId) {
    static D1Problem of(String code, String message) {
        return new D1Problem(code, message, UUID.randomUUID());
    }

    static ResponseEntity<D1Problem> response(int status, String code, String message) {
        return ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .body(of(code, message));
    }
}
