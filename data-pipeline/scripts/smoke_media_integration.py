"""Exercise private local media APIs using only synthetic fixtures."""

import argparse
import getpass
import hashlib
import json
import urllib.error
import urllib.request
import uuid

from smoke_media_upload import png


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--port", type=int, default=8080)
    args = parser.parse_args()
    if not 1 <= args.port <= 65535:
        parser.error("Invalid port")
    base = f"http://127.0.0.1:{args.port}"

    class NoRedirect(urllib.request.HTTPRedirectHandler):
        def redirect_request(self, req, fp, code, msg, headers, newurl):
            return None

    opener = urllib.request.build_opener(urllib.request.ProxyHandler({}), NoRedirect())
    token = None

    def call(method, path, expected=200, body=None, key=None, binary=False):
        headers = {}
        if token:
            headers["Authorization"] = f"Bearer {token}"
        if key:
            headers["Idempotency-Key"] = key
        if isinstance(body, bytes):
            headers["Content-Type"] = "application/octet-stream"
        elif body is not None:
            headers["Content-Type"] = "application/json"
            body = json.dumps(body).encode("utf-8")
        req = urllib.request.Request(base + path, body, headers, method=method)
        try:
            with opener.open(req, timeout=30) as response:
                status, data = response.status, response.read(6 * 1024 * 1024)
        except urllib.error.HTTPError as error:
            status, data = error.code, error.read(65536)
        if status != expected:
            raise SystemExit(f"{method} {path}: expected {expected}, got {status}")
        if binary:
            return data
        return json.loads(data) if data else {}

    email = input("ADMIN email: ").strip()
    password = getpass.getpass("ADMIN password: ")
    token = call("POST", "/api/v1/auth/login", 200, {"email": email, "password": password})[
        "accessToken"
    ]
    del password
    prefix = "/api/v1/admin"
    uploads = prefix + "/media/uploads"
    media = prefix + "/media"

    def upload(data, fmt):
        declaration = {
            "format": fmt,
            "sizeBytes": len(data),
            "sha256": hashlib.sha256(data).hexdigest(),
            "sourceType": "MANUAL",
            "provider": "local-integration-smoke",
            "sourceReference": "synthetic-" + str(uuid.uuid4()),
            "licenseReference": "internal-fixture",
            "provenance": {"synthetic": True},
        }
        result = call("POST", uploads, 201, declaration, str(uuid.uuid4()))
        path = uploads + "/" + result["id"]
        call("PUT", path + "/content", body=data)
        return call("POST", path + "/complete")["assetId"]

    def decide(asset):
        path = media + "/" + asset
        assert call("GET", path)["reviewStatus"] == "PENDING_REVIEW"
        review = {
            "decision": "APPROVED",
            "reason": "Synthetic fixture only",
            "expectedRowVersion": 1,
        }
        rights = {
            "decision": "CLEARED",
            "reason": "Locally generated fixture only",
            "expectedRowVersion": 2,
        }
        assert call("POST", path + "/review", body=review)["rowVersion"] == 2
        stale = dict(rights, expectedRowVersion=1)
        call("POST", path + "/rights", 409, stale)
        assert call("POST", path + "/rights", body=rights)["rowVersion"] == 3

    image_bytes = png()
    image = upload(image_bytes, "PNG")
    # MPEG frame-structure fixture, NOT real speech or a playable audio quality test.
    frames = bytearray(834)
    for offset in (0, 417):
        frames[offset : offset + 3] = bytes((255, 251, 144))
    audio = upload(bytes(frames), "MP3")
    stroke_bytes = json.dumps(
        {"strokes": ["M 0 0 L 1 1"], "medians": [[[0, 0], [1, 1]]]}
    ).encode("utf-8")
    stroke = upload(stroke_bytes, "HANZI_WRITER_JSON")
    assert call("GET", media + "/" + image + "/preview", binary=True) == image_bytes
    assert call("GET", media + "/" + audio + "/preview", binary=True) == bytes(frames)
    print("PASS upload and private preview")

    suffix = uuid.uuid4().hex[:10]
    curriculum = call(
        "POST",
        prefix + "/curriculums",
        201,
        {
            "code": "SMOKE_" + suffix.upper(),
            "name": "Synthetic media smoke " + suffix,
            "version": "1",
        },
    )
    level = call(
        "POST",
        prefix + "/levels",
        201,
        {
            "curriculumId": curriculum["id"],
            "code": "HSK1",
            "name": "Synthetic media smoke",
            "sortOrder": 1,
            "targetVocabularyCount": 1,
        },
    )
    draft = level["draftId"]
    # Random rare Han character reduces collisions with existing test characters.
    hanzi = chr(0x3400 + uuid.uuid4().int % (0x4DBF - 0x3400 + 1))
    word_body = {
        "draftId": draft,
        "hanzi": hanzi,
        "pinyin": "xué",
        "meaningVi": "Synthetic fixture (not a dictionary entry)",
    }
    word = call("POST", prefix + "/words", 201, word_body)
    word_path = prefix + "/words/" + word["id"]
    audio_items = [
        {"assetId": audio, "reading": "xué", "locale": "cmn", "isDefault": True}
    ]

    def replace(path, rev, items, word_slot=True, expected=200):
        body = {"expectedRevisionNo": rev, "items": items}
        if word_slot:
            body["draftId"] = draft
        return call("PUT", path, expected, body)

    replace(word_path + "/audio", 1, audio_items, expected=409)
    for asset in (image, audio, stroke):
        decide(asset)
    print("PASS review, rights and stale version protection")

    assert replace(word_path + "/audio", 1, audio_items)["revisionNo"] == 2
    result = replace(word_path + "/images", 2, [{"assetId": image, "position": 0}])
    assert result["revisionNo"] == 3 and len(result["audio"]) == 1
    updated = call(
        "PATCH",
        word_path,
        body=dict(word_body, expectedRevisionNo=3, meaningVi="Edited synthetic"),
    )
    assert updated["revisionNo"] == 4
    refs = call("GET", media + "/" + audio + "/references")
    assert any(
        row["ownerId"] == word["id"] and row["revisionNo"] == 4
        for row in refs["items"]
    )
    print("PASS word media and revision inheritance")

    character = call(
        "POST",
        prefix + "/characters",
        201,
        {
            "hanzi": hanzi,
            "meaningVi": "Synthetic fixture",
            "readings": [{"pinyin": "xué", "meaningVi": "Synthetic fixture"}],
        },
    )
    char_path = prefix + "/characters/" + character["id"]
    replace(char_path + "/audio", 1, audio_items, False)
    replace(
        char_path + "/stroke-data",
        2,
        [{"assetId": stroke, "strokeVersion": "synthetic-v1"}],
        False,
    )
    call(
        "PUT",
        word_path + "/characters",
        body={
            "draftId": draft,
            "expectedRevisionNo": 4,
            "characters": [
                {"characterId": character["id"], "position": 0, "reading": "xué"}
            ],
        },
    )
    coverage = prefix + "/levels/" + level["id"] + "/media-coverage?draftId=" + draft
    counts = call("GET", coverage)
    for field in (
        "totalWords",
        "wordsWithAudio",
        "wordsWithDefaultAudio",
        "wordsWithImages",
        "totalLinkedCharacters",
        "charactersWithStroke",
        "charactersWithAudio",
    ):
        assert counts[field] == 1, field
    print("PASS character media and draft coverage")
    call(
        "POST",
        media + "/" + audio + "/rights",
        body={
            "decision": "RESTRICTED",
            "reason": "Synthetic rights revocation",
            "expectedRowVersion": 3,
        },
    )
    assert call("GET", coverage)["wordsWithAudio"] == 0
    assert call("GET", coverage)["charactersWithAudio"] == 0
    call(
        "POST",
        word_path + "/restore",
        body={
            "draftId": draft,
            "revisionNo": 3,
            "expectedRevisionNo": 5,
            "reason": "Synthetic restore",
        },
    )
    assert call("GET", coverage)["wordsWithAudio"] == 0
    call(
        "POST",
        media + "/" + image + "/archive",
        body={"reason": "Synthetic archive", "expectedRowVersion": 3},
    )
    call("GET", media + "/" + image + "/preview", 409)
    assert call("GET", coverage)["wordsWithImages"] == 0
    print("PASS rights revocation, restore and archive")
    print("Draft ID:", draft)
    print("Word ID:", word["id"])
    print("MEDIA INTEGRATION SMOKE PASSED (synthetic records only)")


if __name__ == "__main__":
    main()
