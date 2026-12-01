package com.laoban.media.domain;

public enum MediaFormat {

    MP3("audio", "mp3", 2L * 1024 * 1024),
    PNG("images", "png", 5L * 1024 * 1024),
    JPEG("images", "jpg", 5L * 1024 * 1024),
    WEBP("images", "webp", 5L * 1024 * 1024),
    HANZI_WRITER_JSON("strokes", "json", 512L * 1024);

    private final String directory;
    private final String extension;
    private final long maxBytes;

    MediaFormat(String directory, String extension, long maxBytes) {
        this.directory = directory;
        this.extension = extension;
        this.maxBytes = maxBytes;
    }

    public String directory() {
        return directory;
    }

    public String extension() {
        return extension;
    }

    public long maxBytes() {
        return maxBytes;
    }
}
