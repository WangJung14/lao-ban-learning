package com.laoban.learning.infrastructure.json;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.learning.domain.LearningValidationException;

import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Deliberately limited validator for the pinned D1 authoring schema subset. Unknown keywords fail
 * closed.
 */
final class D1AuthoringSchemas {
    private static final Set<String> SUPPORTED =
            Set.of(
                    "$ref",
                    "type",
                    "properties",
                    "required",
                    "additionalProperties",
                    "const",
                    "enum",
                    "oneOf",
                    "allOf",
                    "if",
                    "then",
                    "else",
                    "not",
                    "items",
                    "minItems",
                    "maxItems",
                    "uniqueItems",
                    "minimum",
                    "maximum",
                    "minLength",
                    "maxLength",
                    "pattern",
                    "description");
    private final JsonNode root;

    D1AuthoringSchemas() {
        try (var stream =
                D1AuthoringSchemas.class.getResourceAsStream(
                        "/learning/d1-authoring-schemas.json")) {
            if (stream == null) throw new IllegalStateException("Missing pinned authoring schema");
            root = new ObjectMapper().readTree(stream);
            root.path("components").path("schemas").elements().forEachRemaining(this::checkSchema);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read pinned authoring schema", e);
        }
    }

    private void checkSchema(JsonNode schema) {
        if (!schema.isObject()) throw new IllegalStateException("Unsupported schema node");
        schema.fieldNames()
                .forEachRemaining(
                        k -> {
                            if (!SUPPORTED.contains(k))
                                throw new IllegalStateException("Unsupported schema keyword " + k);
                        });
        if (schema.has("$ref") && resolve(schema.get("$ref").asText()).isMissingNode())
            throw new IllegalStateException("Missing schema ref");
        if (schema.has("properties"))
            schema.get("properties").elements().forEachRemaining(this::checkSchema);
        for (String key : ListKeys.ARRAYS)
            if (schema.has(key)) schema.get(key).elements().forEachRemaining(this::checkSchema);
        for (String key : ListKeys.NODES) if (schema.has(key)) checkSchema(schema.get(key));
        if (schema.has("additionalProperties") && !schema.get("additionalProperties").isBoolean())
            throw new IllegalStateException("Unsupported additionalProperties");
    }

    private static final class ListKeys {
        static final String[] ARRAYS = {"oneOf", "allOf"};
        static final String[] NODES = {"if", "then", "else", "not", "items"};
    }

    private JsonNode resolve(String ref) {
        if (!ref.startsWith("#/components/schemas/"))
            throw new IllegalStateException("External schema ref");
        return root.at(ref.substring(1));
    }

    void require(String schema, JsonNode value) {
        JsonNode node = root.path("components").path("schemas").path(schema);
        if (node.isMissingNode()) throw new IllegalStateException("Unknown schema " + schema);
        if (!matches(node, value, 0))
            throw new LearningValidationException(
                    "INVALID_REQUEST", "Body does not match " + schema);
    }

    private boolean matches(JsonNode s, JsonNode v, int depth) {
        if (depth > 100) throw new IllegalStateException("Schema recursion exceeded");
        int next = depth + 1;
        if (s.has("$ref") && !matches(resolve(s.get("$ref").asText()), v, next)) return false;
        if (s.has("type")
                && !switch (s.get("type").asText()) {
                    case "object" -> v.isObject();
                    case "array" -> v.isArray();
                    case "integer" -> v.isIntegralNumber();
                    case "string" -> v.isTextual();
                    case "boolean" -> v.isBoolean();
                    case "null" -> v.isNull();
                    default -> throw new IllegalStateException("Unsupported schema type");
                }) return false;
        if (s.has("const") && !equal(s.get("const"), v)) return false;
        if (s.has("enum")) {
            boolean found = false;
            for (JsonNode e : s.get("enum"))
                if (equal(e, v)) {
                    found = true;
                    break;
                }
            if (!found) return false;
        }
        if (s.has("oneOf")) {
            int count = 0;
            for (JsonNode x : s.get("oneOf")) if (matches(x, v, next)) count++;
            if (count != 1) return false;
        }
        if (s.has("allOf"))
            for (JsonNode x : s.get("allOf")) if (!matches(x, v, next)) return false;
        if (s.has("not") && matches(s.get("not"), v, next)) return false;
        if (s.has("if")) {
            String key = matches(s.get("if"), v, next) ? "then" : "else";
            if (s.has(key) && !matches(s.get(key), v, next)) return false;
        }
        if (v.isObject()) {
            if (s.has("required"))
                for (JsonNode name : s.get("required")) if (!v.has(name.asText())) return false;
            var fields = v.fields();
            while (fields.hasNext()) {
                var field = fields.next();
                JsonNode child = s.path("properties").path(field.getKey());
                if (child.isMissingNode()) {
                    if (s.has("additionalProperties") && !s.get("additionalProperties").asBoolean())
                        return false;
                } else if (!matches(child, field.getValue(), next)) return false;
            }
        }
        if (v.isArray()) {
            if (s.has("minItems") && v.size() < s.get("minItems").asInt()
                    || s.has("maxItems") && v.size() > s.get("maxItems").asInt()) return false;
            var unique = new HashSet<String>();
            for (JsonNode child : v) {
                if (s.has("items") && !matches(s.get("items"), child, next)) return false;
                if (s.path("uniqueItems").asBoolean(false)
                        && !unique.add(D1CanonicalJson.canonical(child))) return false;
            }
        }
        if (v.isTextual()) {
            String text = v.textValue();
            int length = text.codePointCount(0, text.length());
            if (s.has("minLength") && length < s.get("minLength").asInt()
                    || s.has("maxLength") && length > s.get("maxLength").asInt()) return false;
            if (s.has("pattern")) {
                String regex = s.get("pattern").asText();
                var matcher = Pattern.compile(regex, Pattern.UNICODE_CHARACTER_CLASS).matcher(text);
                if (!(regex.startsWith("^") && regex.endsWith("$")
                        ? matcher.matches()
                        : matcher.find())) return false;
            }
        }
        if (v.isIntegralNumber()) {
            long n = v.longValue();
            if (s.has("minimum") && n < s.get("minimum").asLong()
                    || s.has("maximum") && n > s.get("maximum").asLong()) return false;
        }
        return true;
    }

    private static boolean equal(JsonNode a, JsonNode b) {
        return D1CanonicalJson.canonical(a).equals(D1CanonicalJson.canonical(b));
    }
}
