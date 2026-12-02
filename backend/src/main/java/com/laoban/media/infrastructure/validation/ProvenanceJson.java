package com.laoban.media.infrastructure.validation;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;

/** Reject text PostgreSQL cannot store, and bound JSONB textual expansion before SQL. */
public final class ProvenanceJson {
    public static final int MAX_BYTES = 16384;
    private ProvenanceJson() {}

    public static void validate(JsonNode node) {
        if (node == null || !node.isObject()) {
            throw new IllegalArgumentException("Invalid provenance object");
        }
        if (node.toString().getBytes(StandardCharsets.UTF_8).length > MAX_BYTES || expansion(node, 0) > MAX_BYTES) {
            throw new IllegalArgumentException("Provenance exceeds size limit");
        }
    }

    private static long expansion(JsonNode node, int depth) {
        if (depth > 64) {
            throw new IllegalArgumentException("Provenance nesting exceeds limit");
        }
        if (node.isTextual()) {
            validText(node.textValue());
            return node.toString().getBytes(StandardCharsets.UTF_8).length;
        }
        if (node.isNumber()) {
            var number = node.decimalValue();
            long digits = Math.max(number.precision(), (long) number.precision() - number.scale());
            if (Math.abs((long) number.scale()) > MAX_BYTES || digits > MAX_BYTES) {
                throw new IllegalArgumentException("Provenance number exceeds limit");
            }
            return number.toPlainString().length();
        }
        if (node.isObject()) {
            long size = 2;
            var fields = node.fields();
            while (fields.hasNext()) {
                var field = fields.next();
                validText(field.getKey());
                size += com.fasterxml.jackson.databind.node.TextNode.valueOf(field.getKey()).toString()
                    .getBytes(StandardCharsets.UTF_8).length + 4L + expansion(field.getValue(), depth + 1);
                if (size > MAX_BYTES + 2) {
                    return size;
                }
            }
            return node.isEmpty() ? size : size - 2;
        }
        if (node.isArray()) {
            long size = 2;
            for (JsonNode item : node) {
                size += expansion(item, depth + 1) + 2;
                if (size > MAX_BYTES + 2) {
                    return size;
                }
            }
            return node.isEmpty() ? size : size - 2;
        }
        return node.toString().length();
    }

    private static void validText(String value) {
        if (value.codePoints().anyMatch(cp -> cp == 0 || (cp >= 0xD800 && cp <= 0xDFFF))) {
            throw new IllegalArgumentException("Invalid Unicode in provenance");
        }
    }
}
