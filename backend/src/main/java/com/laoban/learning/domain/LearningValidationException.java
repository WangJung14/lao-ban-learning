package com.laoban.learning.domain;

public class LearningValidationException extends RuntimeException {
    private final String code;

    public LearningValidationException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
