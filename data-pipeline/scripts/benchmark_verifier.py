"""Measure the unchanged verifier implementations using an isolated HTTPX transport.

Input preparation and source mapping reconciliation are prevalidated synthetic fixtures.
Every verification-stage metadata/media request uses the real client and verifier;
the preview bytes are hashed by the real streaming code. No backend or DB is contacted.
This is not evidence of real HSK1 acceptance or end-to-end server latency.
"""

import argparse
import hashlib
import json
import sys
import tempfile
import time
from collections import Counter
from pathlib import Path
from unittest.mock import patch
from uuid import NAMESPACE_URL, uuid5

import httpx


def identity(name):
    return str(uuid5(NAMESPACE_URL, "laoban-r07-synthetic:" + name))


class Fixture:
    def __init__(self, fingerprint, fault):
        self.fault = fault
        self.counts = Counter()
        self.lookups = Counter()
        self.level = identity("level")
        self.draft = identity("draft")
        self.plan = {"strokeVersion": "synthetic-1", "items": {}}
        self.manifest = {"items": {}}
        self.pinned = {}
        self.characters = {}
        self.character_media = {}
        self.words = {}
        self.word_media = {}
        self.assets = {}
        self.previews = {}
        self.readings = {}
        self.mapping = []
        self.baseline_rows = []
        chars = [chr(0x4E00 + i) for i in range(300)]
        self.drift_char = chars[0]
        for char in chars:
            ident = identity("character-" + char)
            asset_id = identity("stroke-" + char)
            metadata = {
                "traditional": "",
                "readings": [{"pinyin": "ā", "meaningVi": "Synthetic"}],
                "strokeCount": 1,
                "radical": "",
                "meaningVi": "Synthetic",
                "notes": "",
            }
            self.plan["items"][char] = {"metadata": metadata}
            self.characters[char] = {
                "id": ident,
                "hanzi": char,
                "revisionNo": 2,
                **metadata,
            }
            self.pinned[char] = {"id": ident, "revisionNo": 2, "assetId": asset_id}
            declaration = self.asset(
                asset_id,
                "HANZI_WRITER_JSON",
                "MANUAL",
                b'{"strokes":["M 0 0 L 1 1"],"medians":[[[0,0],[1,1]]]}',
            )
            self.manifest["items"][char] = {"declaration": declaration}
            self.character_media[ident] = {
                "id": ident,
                "revisionNo": 2,
                "audio": [],
                "strokeData": [{"assetId": asset_id, "strokeVersion": "synthetic-1"}],
            }
        for i in range(504):
            source = str(i + 1)
            hanzi = chars[i % 300]
            if i >= 180:
                hanzi += chars[i // 300]
            pinyin = " ".join("ā" for _ in hanzi)
            word_id = identity("word-" + source)
            audio_id = identity("audio-" + source)
            kind = "NATIVE" if i < 461 else "TTS"
            self.asset(audio_id, "MP3", kind, bytes([i % 256]) * 834)
            contextual = [
                {"hanzi": c, "position": pos, "reading": "ā"}
                for pos, c in enumerate(hanzi)
            ]
            self.readings[source] = contextual
            self.words[word_id] = {
                "id": word_id,
                "draftId": self.draft,
                "hanzi": hanzi,
                "pinyin": pinyin,
                "revisionNo": 3,
                "characters": [
                    {
                        "position": r["position"],
                        "characterId": self.pinned[r["hanzi"]]["id"],
                        "characterRevisionNo": 2,
                        "reading": r["reading"],
                    }
                    for r in contextual
                ],
            }
            self.word_media[word_id] = {
                "id": word_id,
                "revisionNo": 3,
                "audio": [
                    {
                        "assetId": audio_id,
                        "reading": pinyin,
                        "locale": "cmn",
                        "isDefault": True,
                    }
                ],
                "images": [],
            }
            self.mapping.append(
                {
                    "sourceId": source,
                    "wordId": word_id,
                    "hanzi": hanzi,
                    "pinyin": pinyin,
                    "originalRevisionNo": 1,
                    "observedRevisionNo": 3,
                }
            )
            self.baseline_rows.append(
                {
                    "sourceId": source,
                    "wordId": word_id,
                    "hanzi": hanzi,
                    "pinyin": pinyin,
                    "revisionNo": 2,
                    "assetId": audio_id,
                    "sourceType": kind,
                    "defaultType": kind,
                    "status": "VERIFIED",
                    "linked": True,
                    "defaultVerified": True,
                    "reviewStatus": "APPROVED",
                    "rightsStatus": "PENDING",
                }
            )
        self.corrupt_asset = identity("audio-1")
        self.by_id = {row["id"]: row for row in self.characters.values()}
        self.stroke_result = {
            "schemaVersion": "character-stroke-result-1",
            "planFingerprint": fingerprint(self.plan),
            "manifestFingerprint": fingerprint(self.manifest),
            "items": self.pinned,
        }
        self.coverage = {
            "levelId": self.level,
            "draftId": self.draft,
            "totalWords": 504,
            "wordsWithAudio": 504,
            "wordsWithDefaultAudio": 504,
            "wordsWithNativeDefault": 461,
            "wordsWithTtsDefault": 43,
            "wordsWithImages": 0,
            "totalLinkedCharacters": 300,
            "charactersWithStroke": 300,
            "charactersWithAudio": 0,
        }

    def asset(self, ident, fmt, kind, raw):
        declaration = {
            "format": fmt,
            "sizeBytes": len(raw),
            "sha256": hashlib.sha256(raw).hexdigest(),
            "sourceType": kind,
            "provider": "synthetic",
            "sourceReference": ident,
            "licenseReference": "synthetic fixture",
            "provenance": {},
        }
        self.assets[ident] = {
            "id": ident,
            "objectId": identity("object-" + ident),
            "mediaType": "AUDIO" if fmt == "MP3" else "STROKE_DATA",
            "status": "READY",
            "reviewStatus": "APPROVED",
            "rightsStatus": "PENDING",
            "rowVersion": 2,
            **declaration,
        }
        self.previews[ident] = raw
        return declaration

    def task06(self):
        return {
            "schemaVersion": "hybrid-verification-1",
            "runId": identity("task06"),
            "fullAcceptance": True,
            "scopePassed": True,
            "backendCoverageMatchesMappedScope": True,
            "levelId": self.level,
            "draftId": self.draft,
            "totalMapped": 504,
            "authorized": 504,
            "verifiedAuthorized": 504,
            "items": self.baseline_rows,
        }

    def request(self, req):
        assert req.method == "GET", "Verifier attempted a write"
        prefix = "/api/v1/admin/"
        assert req.url.path.startswith(prefix), req.url.path
        parts = req.url.path[len(prefix) :].split("/")
        kind, ident = parts[:2]
        category = kind + ("/" + parts[-1] if len(parts) > 2 else "")
        if kind == "characters" and ident == "lookup":
            category = "characters/lookup"
        self.counts[category] += 1
        if kind == "levels":
            assert ident == self.level
            if len(parts) == 3:
                return httpx.Response(200, json=self.coverage)
            return httpx.Response(
                200,
                json={
                    "id": self.level,
                    "draftId": self.draft,
                    "archived": False,
                    "rowVersion": 7,
                },
            )
        if kind == "characters":
            if ident == "lookup":
                rows = []
                requested = req.url.params.get_list("hanzi")
                assert 1 <= len(requested) <= 100
                for char in requested:
                    self.lookups[char] += 1
                    row = dict(self.characters[char])
                    if (
                        self.fault == "revision-drift"
                        and char == self.drift_char
                        and self.lookups[char] > 1
                    ):
                        row["revisionNo"] = 3
                    rows.append(row)
                return httpx.Response(200, json=rows)
            value = (
                self.character_media[ident] if len(parts) == 3 else self.by_id[ident]
            )
            return httpx.Response(200, json=value)
        if kind == "words":
            if len(parts) == 3:
                value = dict(self.word_media[ident])
                if req.url.params.get("revisionNo") == "2":
                    value["revisionNo"] = 2
            else:
                value = self.words[ident]
            return httpx.Response(200, json=value)
        if kind == "media":
            asset = self.assets[ident]
            if len(parts) == 3:
                raw = self.previews[ident]
                if self.fault == "hash-mismatch" and ident == self.corrupt_asset:
                    raw = bytes([raw[0] ^ 1]) + raw[1:]
                mime = "audio/mpeg" if asset["format"] == "MP3" else "application/json"
                return httpx.Response(200, content=raw, headers={"content-type": mime})
            return httpx.Response(200, json=asset)
        raise AssertionError("Unexpected route " + req.url.path)


def run(source_root, fault):
    # Select exactly one source tree per process. Do not emulate baseline with new code.
    sys.path.insert(0, str(source_root.resolve() / "data-pipeline" / "src"))
    from laoban_pipeline import character_verification as verifier
    from laoban_pipeline.character_media import CharacterMediaClient
    from laoban_pipeline.media.hybrid.checkpoint import fingerprint

    fixture = Fixture(fingerprint, fault)
    with tempfile.TemporaryDirectory(prefix="r07-verifier-") as folder:
        audio_report = Path(folder) / "task06.json"
        audio_report.write_text(json.dumps(fixture.task06()), encoding="utf-8")
        with CharacterMediaClient(
            "http://127.0.0.1:1", transport=httpx.MockTransport(fixture.request)
        ) as client:
            client._access_token = "synthetic-no-network"
            # Only file preparation / source mapping stages are substituted. All
            # byte streaming, revision checks, baseline checks and final passes are real.
            with (
                patch.object(
                    verifier,
                    "vocabulary_validation",
                    return_value={"items": fixture.mapping},
                ),
                patch.object(
                    verifier, "contextual_decisions", return_value=fixture.readings
                ),
                patch.object(
                    verifier,
                    "reconcile",
                    return_value={
                        "valid": True,
                        "items": fixture.mapping,
                        "levelId": fixture.level,
                        "draftId": fixture.draft,
                        "mappingChecksum": "a" * 64,
                    },
                ),
            ):
                started = time.perf_counter()
                result = verifier.verify_coverage(
                    client,
                    fixture.plan,
                    fixture.manifest,
                    fixture.stroke_result,
                    None,
                    None,
                    "synthetic",
                    fixture.level,
                    fixture.draft,
                    None,
                    audio_report,
                    scope="full",
                )
                elapsed = time.perf_counter() - started
    count = sum(fixture.counts.values())
    if "performance" in result:
        assert result["performance"]["httpRequests"] == count
    assert result["expected"] == {"characters": 300, "words": 504, "links": 828}
    assert result["fullAcceptance"] == (fault == "none"), result["failures"][:3]
    if fault == "none":
        assert result["verified"] == {
            "charactersWithMetadataAndStroke": 300,
            "wordsWithLinksAndPreservedAudio": 504,
            "links": 828,
        }
    if fault == "hash-mismatch":
        assert any(
            "checksum mismatch" in row["reason"].lower() for row in result["failures"]
        )
    if fault == "revision-drift":
        assert any(row["kind"] == "CHARACTER" for row in result["failures"])
    return {
        "scope": "synthetic HTTPX transport; input/reconciliation mocked; no real network",
        "fault": fault,
        "httpRequests": count,
        "elapsedSeconds": round(elapsed, 6),
        "requestCategories": dict(fixture.counts),
        "expected": result["expected"],
        "verified": result["verified"],
        "fullAcceptance": result["fullAcceptance"],
        "scopePassed": result["scopePassed"],
        "failures": [
            {"kind": row["kind"], "key": row["key"], "reason": row["reason"]}
            for row in result["failures"]
        ],
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source-root", required=True, type=Path)
    parser.add_argument(
        "--fault", choices=("none", "revision-drift", "hash-mismatch"), default="none"
    )
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    result = run(args.source_root, args.fault)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    with args.output.open("x", encoding="utf-8") as stream:
        json.dump(result, stream, indent=2, ensure_ascii=True)
    print(
        "R07_VERIFIER "
        + json.dumps({k: v for k, v in result.items() if k != "failures"}),
        flush=True,
    )


if __name__ == "__main__":
    main()
