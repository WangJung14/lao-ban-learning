package com.laoban.media.infrastructure.validation;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.media.application.port.out.MediaUploadCodec;
import com.laoban.media.domain.MediaDeclaration;
import com.laoban.media.domain.MediaException;
import com.laoban.media.domain.MediaFormat;
import com.laoban.media.domain.StorageKey;
import com.laoban.media.domain.StoredObject;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Set;

@Component
public final class StrictMediaUploadCodec implements MediaUploadCodec {

    private static final Set<String> FIELDS = Set.of("format","sizeBytes","sha256","sourceType",
        "provider","sourceReference","licenseReference","provenance");
    private static final int[] MPEG1 = {0,32,40,48,56,64,80,96,112,128,160,192,224,256,320};
    private static final int[] MPEG2 = {0,8,16,24,32,40,48,56,64,80,96,112,128,144,160};
    private final ObjectMapper json;

    public StrictMediaUploadCodec(ObjectMapper json) {
        this.json = json;
    }

    private JsonNode parse(byte[] bytes) throws Exception {
        return json.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).readTree(bytes);
    }

    @Override
    public MediaDeclaration decode(byte[] bytes) {
        try {
            JsonNode n = parse(bytes);
            if (n == null || !n.isObject()) {
                throw new IllegalArgumentException();
            }
            var names = n.fieldNames();
            while (names.hasNext()) {
                if (!FIELDS.contains(names.next())) {
                    throw new IllegalArgumentException();
                }
            }
            var format = MediaFormat.valueOf(text(n, "format"));
            JsonNode size = n.get("sizeBytes");
            if (size == null || !size.isIntegralNumber() || !size.canConvertToLong()) {
                throw new IllegalArgumentException();
            }
            var object = new StoredObject(new StorageKey(format, text(n,"sha256")), size.longValue());
            JsonNode provenance = n.has("provenance") ? n.get("provenance") : json.createObjectNode();
            ProvenanceJson.validate(provenance);
            return new MediaDeclaration(object, MediaDeclaration.SourceType.valueOf(text(n,"sourceType")),
                text(n,"provider"), text(n,"sourceReference"), text(n,"licenseReference"), provenance.toString());
        } catch (Exception invalid) {
            throw new MediaException(MediaException.Kind.INVALID, "Invalid media declaration");
        }
    }

    private static String text(JsonNode n, String name) {
        JsonNode value = n.get(name);
        if (value == null || !value.isTextual()) {
            throw new IllegalArgumentException();
        }
        return value.textValue();
    }

    @Override
    public void validate(MediaFormat format, byte[] bytes) {
        try {
            switch (format) {
                case MP3 -> mp3(bytes);
                case PNG, JPEG -> image(format, bytes);
                case WEBP -> webp(bytes);
                case HANZI_WRITER_JSON -> stroke(bytes);
            }
        } catch (Exception invalid) {
            throw new MediaException(MediaException.Kind.INVALID_BYTES, "Invalid or unsupported media content");
        }
    }

    // Validate MPEG Layer III frame boundaries, not decoded audio or pronunciation.
    private static void mp3(byte[] b) {
        int at = 0;
        int end = b.length;
        if (end >= 10 && ascii(b, 0, "ID3")) {
            int size = 0;
            for (int i = 6; i < 10; i++) {
                int octet = b[i] & 255;
                require(octet < 128);
                size = (size << 7) | octet;
            }
            require((b[3] & 255) >= 2 && (b[3] & 255) <= 4);
            at = 10 + size + (((b[3] & 255) == 4 && (b[5] & 16) != 0) ? 10 : 0);
        }
        if (end >= 128 && ascii(b, end - 128, "TAG")) {
            end -= 128;
        }
        int count = 0;
        int previousRate = 0;
        while (at + 4 <= end) {
            int h = ((b[at] & 255) << 24) | ((b[at+1] & 255) << 16)
                | ((b[at+2] & 255) << 8) | (b[at+3] & 255);
            int version = (h >>> 19) & 3;
            int layer = (h >>> 17) & 3;
            int bitrate = (h >>> 12) & 15;
            int rateIndex = (h >>> 10) & 3;
            require((h & 0xffe00000) == 0xffe00000 && version != 1 && layer == 1
                && bitrate > 0 && bitrate < 15 && rateIndex < 3);
            int rate = new int[]{44100,48000,32000}[rateIndex] / (version == 3 ? 1 : version == 2 ? 2 : 4);
            int kbps = (version == 3 ? MPEG1 : MPEG2)[bitrate];
            int length = (version == 3 ? 144000 : 72000) * kbps / rate + ((h >>> 9) & 1);
            require(length >= 24 && at + length <= end && (previousRate == 0 || previousRate == rate));
            previousRate = rate;
            at += length;
            count++;
        }
        require(at == end && count >= 2);
    }

    private static void image(MediaFormat format, byte[] b) throws Exception {
        if (format == MediaFormat.PNG) {
            pngBoundary(b);
        } else {
            jpegBoundary(b);
        }
        try (var input = ImageIO.createImageInputStream(new ByteArrayInputStream(b))) {
            require(input != null);
            var readers = ImageIO.getImageReaders(input);
            require(readers.hasNext());
            var reader = readers.next();
            try {
                require(reader.getFormatName().equalsIgnoreCase(format == MediaFormat.PNG ? "png" : "jpeg"));
                reader.setInput(input, true, true);
                dimensions(reader.getWidth(0), reader.getHeight(0));
                require(reader.read(0) != null);
            } finally {
                reader.dispose();
            }
        }
    }

    // Parse PNG chunks through the first IEND and reject trailing bytes.
    private static void pngBoundary(byte[] b) {
        require(b.length >= 20 && (b[0] & 255) == 137 && ascii(b, 1, "PNG")
            && b[4] == 13 && b[5] == 10 && b[6] == 26 && b[7] == 10);
        int at = 8;
        while (at + 12 <= b.length) {
            long length = ((long)(b[at] & 255) << 24) | ((long)(b[at+1] & 255) << 16)
                | ((long)(b[at+2] & 255) << 8) | (b[at+3] & 255);
            require(length <= b.length - at - 12L);
            boolean end = ascii(b, at+4, "IEND");
            at += (int)length + 12;
            if (end) {
                require(length == 0 && at == b.length);
                return;
            }
        }
        throw new IllegalArgumentException("Missing PNG end");
    }

    // Walk JPEG marker segments and entropy-coded scans; FF00 is a stuffed data byte.
    private static void jpegBoundary(byte[] b) {
        require(b.length >= 4 && (b[0]&255)==255 && (b[1]&255)==216);
        int at = 2;
        boolean scan = false;
        while (at < b.length) {
            if (scan && (b[at]&255)!=255) {
                at++;
                continue;
            }
            require((b[at++]&255)==255);
            while (at < b.length && (b[at]&255)==255) {
                at++;
            }
            require(at < b.length);
            int marker = b[at++]&255;
            if (scan && (marker==0 || (marker>=208 && marker<=215))) {
                continue;
            }
            if (marker==217) {
                require(at==b.length);
                return;
            }
            scan = false;
            require(marker!=216 && marker!=0 && !(marker>=208 && marker<=215) && at+2<=b.length);
            int length = ((b[at]&255)<<8)|(b[at+1]&255);
            require(length>=2 && length<=b.length-at);
            at += length;
            scan = marker==218;
        }
        throw new IllegalArgumentException("Missing JPEG end");
    }

    // WebP container and still-image headers only; animated WebP is outside MVP.
    private static void webp(byte[] b) {
        require(b.length >= 20 && ascii(b,0,"RIFF") && ascii(b,8,"WEBP")
            && le(b,4,4) == b.length - 8);
        int at = 12;
        int pictures = 0;
        while (at + 8 <= b.length) {
            long n = le(b,at+4,4);
            require(n <= b.length - at - 8L);
            int start = at + 8;
            if (ascii(b,at,"VP8X")) {
                require(n == 10 && (b[start] & 2) == 0);
                dimensions((int)le(b,start+4,3)+1,(int)le(b,start+7,3)+1);
            } else if (ascii(b,at,"VP8 ")) {
                require(n >= 10 && (b[start] & 1) == 0 && (b[start+3] & 255) == 157
                    && (b[start+4] & 255) == 1 && (b[start+5] & 255) == 42);
                dimensions((int)le(b,start+6,2)&16383,(int)le(b,start+8,2)&16383);
                pictures++;
            } else if (ascii(b,at,"VP8L")) {
                require(n >= 5 && (b[start] & 255) == 47);
                long bits = le(b,start+1,4);
                require((bits >>> 29) == 0);
                dimensions((int)(bits & 16383)+1,(int)((bits >>> 14)&16383)+1);
                pictures++;
            } else {
                require(!ascii(b,at,"ANIM") && !ascii(b,at,"ANMF"));
            }
            at = start + (int)n + (int)(n & 1);
        }
        require(at == b.length && pictures == 1);
    }

    @Override
    public int strokeCount(byte[] bytes) {
        try {
            require(bytes.length <= MediaFormat.HANZI_WRITER_JSON.maxBytes());
            return stroke(bytes);
        } catch (Exception invalid) {
            throw new MediaException(MediaException.Kind.INVALID_BYTES, "Invalid stroke content");
        }
    }

    private int stroke(byte[] bytes) throws Exception {
        require(bytes.length > 0 && bytes.length <= MediaFormat.HANZI_WRITER_JSON.maxBytes());
        // Jackson auto-detects BOMs and alternate encodings for byte streams.
        // Match the Python preflight: strict, BOM-free UTF-8 only.
        String document = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        require(!document.isEmpty() && document.charAt(0) != '\uFEFF');
        JsonNode n = json.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).readTree(document);
        require(n != null && n.isObject());
        var keys = n.fieldNames();
        while (keys.hasNext()) {
            require(Set.of("strokes", "medians", "radStrokes").contains(keys.next()));
        }
        JsonNode strokes = n.path("strokes");
        JsonNode medians = n.path("medians");
        require(strokes.isArray() && medians.isArray() && !strokes.isEmpty()
            && strokes.size() <= 64 && strokes.size() == medians.size());
        if (n.has("radStrokes")) {
            require(n.get("radStrokes").isArray());
            var seen = new java.util.HashSet<Integer>();
            for (JsonNode index : n.get("radStrokes")) {
                require(index.isIntegralNumber() && index.canConvertToInt()
                    && index.intValue() >= 0 && index.intValue() < strokes.size()
                    && seen.add(index.intValue()));
            }
        }
        for (int i = 0; i < strokes.size(); i++) {
            require(strokes.get(i).isTextual() && SvgStrokePath.valid(strokes.get(i).textValue()));
            JsonNode median = medians.get(i);
            require(median.isArray() && median.size() >= 2 && median.size() <= 4096);
            for (JsonNode point : median) {
                require(point.isArray() && point.size() == 2);
                for (JsonNode coordinate : point) {
                    require(coordinate.isNumber() && Double.isFinite(coordinate.doubleValue())
                        && Math.abs(coordinate.doubleValue()) <= 10000);
                }
            }
        }
        return strokes.size();
    }

    private static void dimensions(int width, int height) {
        require(width > 0 && height > 0 && width <= 4096 && height <= 4096
            && (long)width * height <= 16000000);
    }

    private static boolean ascii(byte[] b, int at, String s) {
        if (at < 0 || at + s.length() > b.length) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            if (b[at+i] != (byte)s.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    private static long le(byte[] b, int at, int count) {
        long value = 0;
        for (int i = 0; i < count; i++) {
            value |= (long)(b[at+i] & 255) << (8*i);
        }
        return value;
    }

    private static void require(boolean condition) {
        if (!condition) {
            throw new IllegalArgumentException("Invalid media structure");
        }
    }
}
