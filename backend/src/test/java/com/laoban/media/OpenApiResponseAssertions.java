package com.laoban.media;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Strict test-only validator for the OpenAPI 3.0 response-schema vocabulary used by Task 08.
 * Unknown schema keywords/formats fail rather than being silently skipped.
 */
final class OpenApiResponseAssertions {
    private static final Set<String> KEYWORDS =
            Set.of(
                    "$ref",
                    "allOf",
                    "type",
                    "format",
                    "nullable",
                    "required",
                    "properties",
                    "additionalProperties",
                    "items",
                    "enum",
                    "pattern",
                    "minimum",
                    "maximum",
                    "minLength",
                    "maxLength",
                    "minItems",
                    "maxItems",
                    "description",
                    "title",
                    "example");

    private OpenApiResponseAssertions() {}

    static JsonNode contract(ObjectMapper json, String name) throws Exception {
        Path path = Path.of("..", "contracts", "openapi", name + ".json");
        if (!Files.exists(path)) {
            path = Path.of("contracts", "openapi", name + ".json");
        }
        return json.readTree(Files.readString(path));
    }

    static void response(
            JsonNode contract,
            String method,
            String path,
            int status,
            String mime,
            JsonNode payload) {
        JsonNode schema =
                contract.path("paths")
                        .path(path)
                        .path(method.toLowerCase(java.util.Locale.ROOT))
                        .path("responses")
                        .path(String.valueOf(status))
                        .path("content")
                        .path(mime)
                        .path("schema");
        assertThat(schema.isObject()).as(method + " " + path + " " + status + " " + mime).isTrue();
        validate(contract, schema, payload, "$");
    }

    static void binary(JsonNode contract, String path, String mime, byte[] bytes) {
        JsonNode schema =
                contract.path("paths")
                        .path(path)
                        .path("get")
                        .path("responses")
                        .path("200")
                        .path("content")
                        .path(mime)
                        .path("schema");
        assertThat(schema.path("type").asText()).isEqualTo("string");
        assertThat(schema.path("format").asText()).isEqualTo("binary");
        assertThat(bytes).isNotEmpty();
    }

    static void validate(JsonNode document, JsonNode schema, JsonNode value, String path) {
        assertThat(schema.isObject()).as(path + " schema").isTrue();
        schema.fieldNames()
                .forEachRemaining(
                        key ->
                                assertThat(KEYWORDS)
                                        .as(path + " unsupported schema keyword " + key)
                                        .contains(key));
        if (schema.has("$ref")) {
            String ref = schema.get("$ref").asText();
            assertThat(ref).startsWith("#/components/schemas/");
            JsonNode target = document.at(ref.substring(1));
            assertThat(target.isObject()).as("Unresolved " + ref).isTrue();
            validate(document, target, value, path);
            return;
        }
        assertThat(value.isMissingNode()).as(path + " is missing").isFalse();
        if (value.isNull()) {
            assertThat(schema.path("nullable").asBoolean(false)).as(path + " nullable").isTrue();
            return;
        }
        for (JsonNode item : schema.path("allOf")) {
            validate(document, item, value, path);
        }
        String type = schema.path("type").asText();
        boolean correct =
                switch (type) {
                    case "object" -> value.isObject();
                    case "array" -> value.isArray();
                    case "string" -> value.isTextual();
                    case "integer" -> value.isIntegralNumber();
                    case "number" -> value.isNumber();
                    case "boolean" -> value.isBoolean();
                    case "" -> schema.has("allOf");
                    default -> throw new AssertionError(path + " unsupported schema type " + type);
                };
        assertThat(correct)
                .as(path + " expected " + type + " but got " + value.getNodeType())
                .isTrue();
        if (schema.has("enum")) {
            boolean match = false;
            for (JsonNode allowed : schema.get("enum")) {
                match |= allowed.equals(value);
            }
            assertThat(match).as(path + " enum").isTrue();
        }
        for (JsonNode required : schema.path("required")) {
            assertThat(value.has(required.asText()))
                    .as(path + "." + required.asText() + " required")
                    .isTrue();
        }
        if (value.isObject()) {
            var fields = value.fields();
            while (fields.hasNext()) {
                var entry = fields.next();
                String child = path + "." + entry.getKey();
                JsonNode property = schema.path("properties").path(entry.getKey());
                if (!property.isMissingNode()) {
                    validate(document, property, entry.getValue(), child);
                } else if (schema.path("additionalProperties").isObject()) {
                    validate(document, schema.get("additionalProperties"), entry.getValue(), child);
                } else if (schema.has("additionalProperties")) {
                    assertThat(schema.path("additionalProperties").asBoolean())
                            .as(child + " unexpected")
                            .isTrue();
                }
            }
        }
        if (value.isArray()) {
            for (int i = 0; i < value.size(); i++) {
                validate(document, schema.path("items"), value.get(i), path + "[" + i + "]");
            }
            bounds(schema, "minItems", "maxItems", value.size(), path);
        }
        if (value.isNumber()) {
            if (schema.has("minimum")) {
                assertThat(value.decimalValue())
                        .as(path)
                        .isGreaterThanOrEqualTo(schema.get("minimum").decimalValue());
            }
            if (schema.has("maximum")) {
                assertThat(value.decimalValue())
                        .as(path)
                        .isLessThanOrEqualTo(schema.get("maximum").decimalValue());
            }
        }
        if (value.isTextual()) {
            String text = value.asText();
            bounds(schema, "minLength", "maxLength", text.codePointCount(0, text.length()), path);
            if (schema.has("pattern")) {
                assertThat(Pattern.compile(schema.get("pattern").asText()).matcher(text).find())
                        .as(path + " pattern")
                        .isTrue();
            }
        }
        switch (schema.path("format").asText()) {
            case "" -> {}
            case "uuid" ->
                    assertThat(UUID.fromString(value.asText()).toString())
                            .as(path + " canonical UUID")
                            .isEqualToIgnoringCase(value.asText());
            case "date-time" -> OffsetDateTime.parse(value.asText());
            case "int64" -> assertThat(value.canConvertToLong()).as(path + " int64").isTrue();
            case "int32" -> assertThat(value.canConvertToInt()).as(path + " int32").isTrue();
            case "uri" -> java.net.URI.create(value.asText());
            default ->
                    throw new AssertionError(
                            path + " unsupported schema format " + schema.path("format"));
        }
    }

    private static void bounds(JsonNode schema, String min, String max, int actual, String path) {
        if (schema.has(min)) {
            assertThat(actual).as(path + " " + min).isGreaterThanOrEqualTo(schema.get(min).asInt());
        }
        if (schema.has(max)) {
            assertThat(actual).as(path + " " + max).isLessThanOrEqualTo(schema.get(max).asInt());
        }
    }
}
