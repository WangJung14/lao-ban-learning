package com.laoban.media;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Reusable synthetic, publishable HTTP fixture. No production data or rights. */
abstract class ReleaseRegressionTestSupport extends MediaApiTestSupport {
    record Fixture(
            String admin,
            String user,
            String levelId,
            String firstDraft,
            String topicId,
            String wordId,
            String charId,
            UUID audio,
            UUID stroke,
            byte[] audioBytes,
            byte[] strokeBytes) {
        String levelPath() {
            return "/api/v1/admin/levels/" + levelId;
        }

        String mediaPath() {
            return "/api/v1/media/" + audio + "/content";
        }
    }

    Fixture createFixture(String hanzi) throws Exception {
        return createFixture(hanzi, null, null, "R06 fixture " + hanzi);
    }

    Fixture createFixture(String hanzi, String existingCurriculum, UUID sharedAudio, String meaning)
            throws Exception {
        String admin = token("ADMIN");
        String user = token("USER");
        String prefix = "/api/v1/admin";
        byte[] audioBytes = frames();
        byte[] strokeBytes =
                "{\"strokes\":[\"M 0 0 L 1 1\"],\"medians\":[[[0,0],[1,1]]]}"
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        UUID audio =
                sharedAudio == null
                        ? uploadFixture(admin, audioBytes, "MP3", "NATIVE", "r05-audio-" + hanzi)
                        : sharedAudio;
        UUID stroke =
                uploadFixture(
                        admin,
                        strokeBytes,
                        "HANZI_WRITER_JSON",
                        "MANUAL",
                        "release-stroke-" + hanzi,
                        hanzi);
        if (sharedAudio == null) {
            approve(admin, audio);
        }
        approve(admin, stroke);
        String curriculumId = existingCurriculum;
        if (curriculumId == null) {
            var curriculum =
                    call(
                            admin,
                            "POST",
                            prefix + "/curriculums",
                            Map.of(
                                    "code",
                                    "R_" + UUID.randomUUID().toString().substring(0, 8),
                                    "name",
                                    "Release fixture " + hanzi,
                                    "version",
                                    "1"),
                            201);
            curriculumId = curriculum.get("id").asText();
        }
        var level =
                call(
                        admin,
                        "POST",
                        prefix + "/levels",
                        Map.of(
                                "curriculumId",
                                curriculumId,
                                "code",
                                "L_" + UUID.randomUUID().toString().substring(0, 8),
                                "name",
                                "Original level",
                                "sortOrder",
                                existingCurriculum == null ? 1 : 2,
                                "targetVocabularyCount",
                                1),
                        201);
        String levelId = level.get("id").asText();
        String firstDraft = level.get("draftId").asText();
        var topic =
                call(
                        admin,
                        "POST",
                        prefix + "/topics",
                        Map.of(
                                "levelId",
                                levelId,
                                "draftId",
                                firstDraft,
                                "code",
                                "TEST",
                                "name",
                                "Frozen topic",
                                "nameZh",
                                "测试",
                                "description",
                                "Fixture",
                                "sortOrder",
                                1),
                        201);
        String topicId = topic.get("id").asText();
        var word =
                call(
                        admin,
                        "POST",
                        prefix + "/words",
                        Map.of(
                                "draftId",
                                firstDraft,
                                "hanzi",
                                hanzi.repeat(2),
                                "pinyin",
                                "chángcháng",
                                "meaningVi",
                                meaning,
                                "topicIds",
                                java.util.List.of(topicId)),
                        201);
        String wordId = word.get("id").asText();
        String wordPath = prefix + "/words/" + wordId;
        var character =
                call(
                        admin,
                        "POST",
                        prefix + "/characters",
                        Map.of(
                                "hanzi",
                                hanzi,
                                "readings",
                                java.util.List.of(
                                        Map.of(
                                                "pinyin",
                                                "cháng",
                                                "meaningVi",
                                                "Synthetic reading")),
                                "meaningVi",
                                "Synthetic character",
                                "strokeCount",
                                1),
                        201);
        String charId = character.get("id").asText();
        call(
                admin,
                "PUT",
                prefix + "/characters/" + charId + "/stroke-data",
                Map.of(
                        "expectedRevisionNo",
                        1,
                        "items",
                        java.util.List.of(Map.of("assetId", stroke, "strokeVersion", "fixture"))),
                200);
        call(
                admin,
                "PUT",
                wordPath + "/audio",
                Map.of(
                        "draftId",
                        firstDraft,
                        "expectedRevisionNo",
                        1,
                        "items",
                        java.util.List.of(
                                Map.of(
                                        "assetId",
                                        audio,
                                        "reading",
                                        "chángcháng",
                                        "locale",
                                        "cmn",
                                        "isDefault",
                                        true))),
                200);
        call(
                admin,
                "PUT",
                wordPath + "/characters",
                Map.of(
                        "draftId",
                        firstDraft,
                        "expectedRevisionNo",
                        2,
                        "characters",
                        java.util.List.of(
                                Map.of("characterId", charId, "position", 0, "reading", "cháng"),
                                Map.of("characterId", charId, "position", 1, "reading", "cháng"))),
                200);
        return new Fixture(
                admin,
                user,
                levelId,
                firstDraft,
                topicId,
                wordId,
                charId,
                audio,
                stroke,
                audioBytes,
                strokeBytes);
    }

    record Prepared(
            Fixture fixture,
            String draft,
            String active,
            Map<String, Object> body,
            String contentDigest,
            String decisionId) {}

    Prepared prepare(Fixture fixture, String draft, String active) throws Exception {
        String admin = fixture.admin();
        var release = call(admin, "GET", "/api/v1/admin/releases/" + draft, null, 200);
        if (release.get("version").asText().startsWith("draft-")) {
            call(
                    admin,
                    "PATCH",
                    "/api/v1/admin/releases/" + draft + "/version",
                    Map.of(
                            "expectedDraftVersion",
                            release.get("draftVersion").asLong(),
                            "version",
                            "release-1",
                            "reason",
                            "R05 fixture"),
                    200);
        }
        Map<String, Object> body = new HashMap<>();
        body.put("draftId", draft);
        body.put(
                "expectedDraftVersion",
                call(admin, "GET", fixture.levelPath(), null, 200).get("rowVersion").asLong());
        body.put("expectedActiveReleaseId", active);
        var report = call(admin, "POST", fixture.levelPath() + "/publish-validation", body, 200);
        String digest = report.get("contentDigest").asText();
        var rights = new HashMap<String, Object>();
        rights.put("contentDigest", digest);
        rights.put("expectedDraftVersion", body.get("expectedDraftVersion"));
        rights.put("expectedDecisionId", null);
        rights.put("status", "CLEARED");
        rights.put("offlineAllowed", false);
        rights.put("evidenceReference", "Synthetic R05 fixture");
        rights.put("reason", "Test");
        var decision =
                call(
                        admin,
                        "POST",
                        "/api/v1/admin/releases/" + draft + "/text-rights",
                        rights,
                        201);
        var approved = call(admin, "POST", fixture.levelPath() + "/publish-validation", body, 200);
        assertThat(approved.get("valid").asBoolean()).as("valid fixture " + approved).isTrue();
        body.put("validationDigest", approved.get("validationDigest").asText());
        body.put("reason", "R05 publication");
        return new Prepared(fixture, draft, active, body, digest, decision.get("id").asText());
    }

    Prepared initial(String hanzi) throws Exception {
        var fixture = createFixture(hanzi);
        return prepare(fixture, fixture.firstDraft(), null);
    }

    Prepared replacement(Prepared previous, String version) throws Exception {
        var fixture = previous.fixture();
        var draft =
                call(
                        fixture.admin(),
                        "POST",
                        fixture.levelPath() + "/drafts",
                        Map.of("version", version),
                        201);
        return prepare(fixture, draft.get("draftId").asText(), previous.draft());
    }

    void publish(Prepared p) throws Exception {
        call(p.fixture().admin(), "POST", p.fixture().levelPath() + "/publish", p.body(), 200);
    }
}
