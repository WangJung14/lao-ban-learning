package com.laoban.learning.infrastructure.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.laoban.learning.domain.LearningValidationException;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

class D1CanonicalJsonTest {
    private static byte[] raw(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void canonicalUtf16KeyOrderAndUnicode() {
        var n =
                D1CanonicalJson.parse(
                        raw(
                                "{\"z\":null,\"é\":\"你好\",\"a\":[true,1],\"😀\":\"x\",\"\uE000\":false}"));
        assertThat(D1CanonicalJson.canonical(n))
                .isEqualTo(
                        "{\"a\":[true,1],\"z\":null,\"é\":\"你好\",\"😀\":\"x\",\"\uE000\":false}");
        assertThat(D1CanonicalJson.digest(D1CanonicalJson.parse(raw("{\"b\":2,\"a\":1}"))))
                .isEqualTo("43258cff783fe7036d8a43033f830adfc60ec037382473548ac742b888292777");
    }

    @Test
    void rejectsAmbiguousOrMalformedWireInputs() {
        for (String value :
                new String[] {
                    "{\"a\":1,\"a\":2}",
                    "-0",
                    "1.0",
                    "1e0",
                    "9007199254740992",
                    "\"e\\u0301\"",
                    "\"\\uD800\"",
                    "{} {}",
                    "[".repeat(33) + "0" + "]".repeat(33)
                }) {
            assertThatThrownBy(() -> D1CanonicalJson.parse(raw(value)))
                    .as(value)
                    .isInstanceOf(LearningValidationException.class);
        }
        assertThatThrownBy(() -> D1CanonicalJson.parse(new byte[] {(byte) 0xc3, (byte) 0x28}))
                .isInstanceOf(LearningValidationException.class);
        assertThatThrownBy(() -> D1CanonicalJson.parse(new byte[262145]))
                .isInstanceOf(LearningValidationException.class);
    }

    @Test
    void createRequiresExplicitNullAndRejectsUnexpectedFields() {
        var codec = new JacksonD1AuthoringCodec();
        String id = "00000000-0000-4000-8000-000000000001";
        String digest = "a".repeat(64);
        String body =
                "{\"expectedActiveReleaseId\":null,\"baseReleaseId\":null,\"versionCode\":\"v1\",\"reason\":\"fixture\","
                    + "\"requestId\":\""
                        + id
                        + "\",\"dependency\":{\"levelId\":\""
                        + id
                        + "\",\"releaseId\":\""
                        + id
                        + "\",\"contentDigest\":\""
                        + digest
                        + "\"}}";
        assertThat(codec.create(raw(body)).baseRelease()).isNull();
        assertThatThrownBy(() -> codec.create(raw(body.replace("\"baseReleaseId\":null,", ""))))
                .isInstanceOf(LearningValidationException.class);
        assertThatThrownBy(
                        () ->
                                codec.create(
                                        raw(
                                                body.replace(
                                                        "\"reason\":\"fixture\"",
                                                        "\"reason\":\"fixture\",\"actorId\":\""
                                                                + id
                                                                + "\""))))
                .isInstanceOf(LearningValidationException.class);
    }
}
