package com.laoban.media.api;

import com.laoban.media.application.port.in.PublicMediaService;

import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

import java.util.Arrays;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/media")
public class PublicMediaController {
    private final PublicMediaService service;

    public PublicMediaController(PublicMediaService service) {
        this.service = service;
    }

    @GetMapping("/{assetId}/content")
    public ResponseEntity<byte[]> content(
            @PathVariable UUID assetId,
            @RequestHeader(value = "If-None-Match", required = false) String condition) {
        var media = service.content(assetId);
        String tag = "\"" + media.sha256() + "\"";
        String mime =
                switch (media.format()) {
                    case MP3 -> "audio/mpeg";
                    case PNG -> "image/png";
                    case JPEG -> "image/jpeg";
                    case WEBP -> "image/webp";
                    case HANZI_WRITER_JSON -> "application/json";
                };
        var headers = new HttpHeaders();
        headers.setETag(tag);
        headers.setCacheControl("private, no-cache");
        headers.set("X-Content-Type-Options", "nosniff");
        if (condition != null
                && Arrays.stream(condition.split(","))
                        .map(String::strip)
                        .anyMatch(
                                value ->
                                        value.equals("*")
                                                || value.equals(tag)
                                                || value.equals("W/" + tag)))
            return new ResponseEntity<>(null, headers, HttpStatus.NOT_MODIFIED);
        headers.setContentType(MediaType.parseMediaType(mime));
        headers.setContentLength(media.bytes().length);
        return new ResponseEntity<>(media.bytes(), headers, HttpStatus.OK);
    }
}
