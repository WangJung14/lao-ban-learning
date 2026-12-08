import json
import tempfile
import unittest
import uuid
import zipfile
from pathlib import Path
from source_audit import source, digest
from evidence import compare_package, reconcile
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[4] / "scripts/offline"))
from test_verify_package import archive


class SourceTests(unittest.TestCase):
    def test_shape_and_rejections(self):
        x = [
            {
                "id": 1,
                "hanzi": "好好",
                "pinyin": "hǎohǎo",
                "meaning_vi": "Tốt",
                "meaning_en": "Good",
            }
        ]
        expected = {"words": 1, "characters": 1, "links": 2}
        with tempfile.TemporaryDirectory() as d:
            p = Path(d) / "source.json"

            def run(rows, sha=None):
                b = json.dumps(rows, ensure_ascii=False).encode()
                p.write_bytes(b)
                return source(p, sha or digest(b), expected)

            _, r = run(x)
            self.assertEqual(r["nfcDifferences"]["meaning_vi"], 1)
            for rows in (
                [{**x[0], "id": 2}],
                [{**x[0], "hanzi": "A好"}],
                [{**x[0], "meaning_vi": ""}],
                [{**x[0], "extra": 1}],
                [],
            ):
                with self.assertRaises(ValueError):
                    run(rows)
            with self.assertRaisesRegex(ValueError, "SOURCE_SHA"):
                run(x, "0" * 64)
            b = b'[{"id":1,"id":1}]'
            p.write_bytes(b)
            with self.assertRaisesRegex(ValueError, "DUPLICATE_JSON_KEY"):
                source(p, digest(b), expected)

    def test_archive_negative_pins(self):
        rows = [
            {
                "id": 1,
                "hanzi": "好好",
                "pinyin": "hǎohǎo",
                "meaning_vi": "Tốt",
                "meaning_en": "Good",
            }
        ]
        with tempfile.TemporaryDirectory() as d:
            p = Path(d) / "fixture.zip"
            sha = archive(p)
            with self.assertRaisesRegex(ValueError, "PACKAGE_RELEASE_PIN"):
                compare_package(
                    rows, p, sha, "00000000-0000-4000-8000-000000000001", "a" * 64
                )
            with self.assertRaisesRegex(ValueError, "archive checksum mismatch"):
                compare_package(
                    rows, p, "0" * 64, "00000000-0000-4000-8000-000000000001", "a" * 64
                )

    def test_report_reconciliation_and_tamper(self):
        rows = [
            {
                "id": 1,
                "hanzi": "好好",
                "pinyin": "hǎohǎo",
                "meaning_vi": "Tốt",
                "meaning_en": "Good",
            }
        ]
        ids = [str(uuid.uuid4()) for _ in range(6)]
        level, draft, run, word, asset, char = ids
        stroke = str(uuid.uuid4())
        a = {
            "schemaVersion": "hybrid-verification-1",
            "levelId": level,
            "draftId": draft,
            "runId": run,
            "totalMapped": 1,
            "authorized": 1,
            "verifiedAuthorized": 1,
            "fullAcceptance": True,
            "scopePassed": True,
            "backendCoverageMatchesMappedScope": True,
            "verifiedDefaultCounts": {"NATIVE": 1},
            "items": [
                {
                    "sourceId": "1",
                    "wordId": word,
                    "hanzi": "好好",
                    "pinyin": "hǎohǎo",
                    "status": "VERIFIED",
                    "linked": True,
                    "defaultVerified": True,
                    "reviewStatus": "APPROVED",
                    "rightsStatus": "PENDING",
                    "revisionNo": 1,
                    "assetId": asset,
                    "defaultType": "NATIVE",
                }
            ],
        }
        with tempfile.TemporaryDirectory() as d:
            ap = Path(d) / "audio.json"
            cp = Path(d) / "character.json"
            ap.write_text(json.dumps(a), encoding="utf-8")
            c = {
                "schemaVersion": "character-coverage-1",
                "levelId": level,
                "draftId": draft,
                "scope": "full",
                "completed": True,
                "fullAcceptance": True,
                "scopePassed": True,
                "backendCoverageAgrees": True,
                "failures": [],
                "task06ReportChecksum": digest(ap.read_bytes()),
                "draftRowVersionBefore": 2,
                "draftRowVersionAfter": 2,
                "expected": {"words": 1, "characters": 1, "links": 2},
                "selected": {"words": 1, "characters": 1, "links": 2},
                "verified": {
                    "charactersWithMetadataAndStroke": 1,
                    "wordsWithLinksAndPreservedAudio": 1,
                    "links": 2,
                },
                "characters": {
                    "好": {
                        "id": char,
                        "assetId": stroke,
                        "revisionNo": 1,
                        "assetRowVersion": 2,
                        "sha256": "b" * 64,
                    }
                },
                "words": {
                    "1": {
                        "wordId": word,
                        "revisionNo": 2,
                        "task06RevisionNo": 1,
                        "linksVerified": 2,
                        "defaultType": "NATIVE",
                        "audioAssets": [
                            {
                                "assetId": asset,
                                "sha256": "a" * 64,
                                "sizeBytes": 20,
                                "rowVersion": 2,
                            }
                        ],
                    }
                },
            }

            def run(candidate):
                cp.write_text(json.dumps(candidate), encoding="utf-8")
                return reconcile(rows, ap, cp)

            self.assertEqual(run(c)["status"], "REPORT_CONSISTENCY_PASS")
            for patch, reason in [
                ({"task06ReportChecksum": "0" * 64}, "REPORT_CHECKSUM"),
                ({"draftRowVersionAfter": 3}, "DRAFT_VERSION"),
                ({"fullAcceptance": False}, "CHARACTER_SCOPE"),
                ({"characters": {}}, "REPORT_MEMBERSHIP"),
                (
                    {"words": {"1": {**c["words"]["1"], "linksVerified": 1}}},
                    "REVISION_LINK",
                ),
            ]:
                with self.assertRaisesRegex(ValueError, reason):
                    run({**c, **patch})

    def test_extended_package_positive_and_negative(self):
        rows = [
            {
                "id": 1,
                "hanzi": "好好",
                "pinyin": "hǎohǎo",
                "meaning_vi": "Tốt",
                "meaning_en": "Good",
            }
        ]
        with tempfile.TemporaryDirectory() as d:
            p = Path(d) / "base.zip"
            archive(p)
            with zipfile.ZipFile(p) as z:
                entries = {name: z.read(name) for name in z.namelist()}
            m = json.loads(entries.pop("manifest.json"))
            w = json.loads(entries["words.json"])
            c = json.loads(entries["characters.json"])
            media = json.loads(entries["media-manifest.json"])
            w[0].update({"pinyin": "hǎohǎo", "meaningVi": "Tốt", "meaningEn": "Good"})
            c[0]["strokeCount"] = 1
            media[0].update(
                {
                    "position": None,
                    "altText": None,
                    "reading": "hǎohǎo",
                    "locale": "zh-CN",
                    "strokeVersion": None,
                }
            )
            old = media[1]["path"]
            stroke = json.dumps(
                {"strokes": ["M 0 0 L 1 1"], "medians": [[[0, 0], [1, 1]]]}
            ).encode()
            new = "media/" + digest(stroke) + ".json"
            entries.pop(old)
            entries[new] = stroke
            media[1].update(
                {
                    "path": new,
                    "sha256": digest(stroke),
                    "sizeBytes": len(stroke),
                    "strokeVersion": "fixture",
                }
            )

            def build(name, words=w, chars=c, media_rows=media):
                out = Path(d) / name
                data = dict(entries)
                data.update(
                    {
                        k: json.dumps(v, ensure_ascii=False).encode()
                        for k, v in [
                            ("words.json", words),
                            ("characters.json", chars),
                            ("media-manifest.json", media_rows),
                        ]
                    }
                )
                manifest = {
                    **m,
                    "entries": [
                        {
                            "path": k,
                            "format": "MP3"
                            if k.endswith(".mp3")
                            else "HANZI_WRITER_JSON"
                            if k.startswith("media/")
                            else "JSON",
                            "sizeBytes": len(v),
                            "sha256": digest(v),
                        }
                        for k, v in sorted(data.items())
                    ],
                }
                with zipfile.ZipFile(out, "w") as z:
                    z.writestr("manifest.json", json.dumps(manifest))
                    for k, v in data.items():
                        z.writestr(k, v)
                return out, digest(out.read_bytes())

            def check(name, **kwargs):
                file, sha = build(name, **kwargs)
                return compare_package(
                    rows, file, sha, m["releaseId"], m["contentDigest"]
                )

            self.assertEqual(
                check("valid.zip")["status"], "PACKAGE_STRUCTURE_PASS_REVIEW_REQUIRED"
            )
            self.assertEqual(
                check("changed.zip", words=[{**w[0], "meaningVi": "Changed"}])[
                    "sourceTextDifferences"
                ],
                1,
            )
            with self.assertRaisesRegex(ValueError, "PACKAGE_DUPLICATE_MEDIA"):
                check("duplicate.zip", media_rows=[*media, media[0]])
            with self.assertRaisesRegex(ValueError, "PACKAGE_MEDIA_CARDINALITY"):
                check(
                    "multi.zip",
                    media_rows=[*media, {**media[0], "assetId": str(uuid.uuid4())}],
                )
            with self.assertRaisesRegex(ValueError, "STROKE_COUNT"):
                check("stroke.zip", chars=[{**c[0], "strokeCount": 2}])
            with self.assertRaisesRegex(ValueError, "PACKAGE_AUDIO_SHAPE"):
                check(
                    "position.zip", media_rows=[{**media[0], "position": 0}, media[1]]
                )


if __name__ == "__main__":
    unittest.main()
