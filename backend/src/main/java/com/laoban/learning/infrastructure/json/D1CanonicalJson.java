package com.laoban.learning.infrastructure.json;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.laoban.learning.domain.D1Authoring;
import com.laoban.learning.domain.LearningValidationException;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HexFormat;

public final class D1CanonicalJson {
    private static final JsonFactory FACTORY =
            JsonFactory.builder()
                    .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                    .streamReadConstraints(
                            StreamReadConstraints.builder()
                                    .maxNestingDepth(33)
                                    .maxNumberLength(17)
                                    .maxStringLength(D1Authoring.MAX_REQUEST_BYTES)
                                    .build())
                    .build();
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    private D1CanonicalJson() {}

    public static JsonNode parse(byte[] raw) {
        return parseBounded(raw, D1Authoring.MAX_REQUEST_BYTES);
    }

    /** PostgreSQL jsonb text can add whitespace; still enforce a bounded strict re-read. */
    public static JsonNode parseStored(byte[] raw) {
        return parseBounded(raw, 1024 * 1024);
    }

    private static JsonNode parseBounded(byte[] raw, int maxBytes) {
        if (raw == null || raw.length > maxBytes) {
            throw invalid("PAYLOAD_TOO_LARGE");
        }
        try {
            String source =
                    StandardCharsets.UTF_8
                            .newDecoder()
                            .onMalformedInput(CodingErrorAction.REPORT)
                            .onUnmappableCharacter(CodingErrorAction.REPORT)
                            .decode(ByteBuffer.wrap(raw))
                            .toString();
            try (JsonParser parser = FACTORY.createParser(source)) {
                if (parser.nextToken() == null) throw invalid("INVALID_REQUEST");
                JsonNode result = read(parser, 0);
                if (parser.nextToken() != null) throw invalid("INVALID_REQUEST");
                return result;
            }
        } catch (IOException | ArithmeticException e) {
            throw invalid("INVALID_REQUEST");
        }
    }

    private static JsonNode read(JsonParser parser, int depth) throws IOException {
        if (depth > 32) throw invalid("INVALID_REQUEST");
        JsonToken token = parser.currentToken();
        return switch (token) {
            case START_OBJECT -> {
                var object = NODES.objectNode();
                while (parser.nextToken() != JsonToken.END_OBJECT) {
                    if (parser.currentToken() != JsonToken.FIELD_NAME)
                        throw invalid("INVALID_REQUEST");
                    String key = parser.currentName();
                    checkText(key);
                    if (parser.nextToken() == null) throw invalid("INVALID_REQUEST");
                    object.set(key, read(parser, depth + 1));
                }
                yield object;
            }
            case START_ARRAY -> {
                var array = NODES.arrayNode();
                while (parser.nextToken() != JsonToken.END_ARRAY) {
                    if (parser.currentToken() == null) throw invalid("INVALID_REQUEST");
                    array.add(read(parser, depth + 1));
                }
                yield array;
            }
            case VALUE_STRING -> {
                String text = parser.getText();
                checkText(text);
                yield NODES.textNode(text);
            }
            case VALUE_NUMBER_INT -> {
                if ("-0".equals(parser.getText())) throw invalid("INVALID_REQUEST");
                long value = parser.getLongValue();
                if (value < -D1Authoring.MAX_REVISION || value > D1Authoring.MAX_REVISION)
                    throw invalid("INVALID_REQUEST");
                yield NODES.numberNode(value);
            }
            case VALUE_TRUE -> NODES.booleanNode(true);
            case VALUE_FALSE -> NODES.booleanNode(false);
            case VALUE_NULL -> NODES.nullNode();
            default -> throw invalid("INVALID_REQUEST");
        };
    }

    private static void checkText(String text) {
        if (!Normalizer.isNormalized(text, Normalizer.Form.NFC)) throw invalid("INVALID_REQUEST");
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isHighSurrogate(c)) {
                if (++i >= text.length() || !Character.isLowSurrogate(text.charAt(i)))
                    throw invalid("INVALID_REQUEST");
            } else if (Character.isLowSurrogate(c)) throw invalid("INVALID_REQUEST");
        }
    }

    /** JS JSON.stringify escaping and UTF-16 key ordering, not PostgreSQL jsonb text order. */
    public static String canonical(JsonNode value) {
        StringBuilder out = new StringBuilder();
        append(value, out, 0);
        return out.toString();
    }

    private static void append(JsonNode v, StringBuilder out, int depth) {
        if (depth > 32 || v == null) throw invalid("INVALID_REQUEST");
        if (v.isObject()) {
            var keys = new ArrayList<String>();
            v.fieldNames().forEachRemaining(keys::add);
            keys.sort(String::compareTo);
            out.append('{');
            for (int i = 0; i < keys.size(); i++) {
                if (i > 0) out.append(',');
                String key = keys.get(i);
                quote(key, out);
                out.append(':');
                append(v.get(key), out, depth + 1);
            }
            out.append('}');
        } else if (v.isArray()) {
            out.append('[');
            for (int i = 0; i < v.size(); i++) {
                if (i > 0) out.append(',');
                append(v.get(i), out, depth + 1);
            }
            out.append(']');
        } else if (v.isTextual()) quote(v.textValue(), out);
        else if (v.isBoolean() || v.isNull()) out.append(v.toString());
        else if (v.isIntegralNumber()
                && v.canConvertToLong()
                && v.longValue() >= -D1Authoring.MAX_REVISION
                && v.longValue() <= D1Authoring.MAX_REVISION) out.append(v.longValue());
        else throw invalid("INVALID_REQUEST");
    }

    private static void quote(String text, StringBuilder out) {
        checkText(text);
        out.append('"');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 32) out.append("\\u00").append(HexFormat.of().toHexDigits((byte) c));
                    else out.append(c);
                }
            }
        }
        out.append('"');
    }

    public static String digest(JsonNode node) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(canonical(node).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static LearningValidationException invalid(String code) {
        return new LearningValidationException(code, "Invalid or oversized D1 JSON");
    }
}
