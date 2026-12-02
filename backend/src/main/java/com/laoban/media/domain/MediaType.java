package com.laoban.media.domain;

public enum MediaType {
    AUDIO,
    IMAGE,
    STROKE_DATA;

    public static MediaType of(MediaFormat format) {
        return switch (format) {
            case MP3 -> AUDIO;
            case PNG, JPEG, WEBP -> IMAGE;
            case HANZI_WRITER_JSON -> STROKE_DATA;
        };
    }

    public boolean supportsWord() {
        return this == AUDIO || this == IMAGE;
    }

    public boolean supportsCharacter() {
        return this == AUDIO || this == STROKE_DATA;
    }
}
