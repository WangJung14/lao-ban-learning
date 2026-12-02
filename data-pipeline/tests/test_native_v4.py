import hashlib
import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from laoban_pipeline.media.audio import native_v4 as v4


def write(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, ensure_ascii=False), encoding="utf-8")


class NativeV4Test(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.base = self.root / "base" / "manifest.json"
        self.req = {"id": "1", "hanzi": "说话", "pinyin": "shuōhuà"}
        self.existing = {"id": "2", "hanzi": "书", "pinyin": "shū"}
        self.audio = b"synthetic test bytes"
        self.sha = hashlib.sha256(self.audio).hexdigest()
        name = "clips/" + "a" * 64 + ".mp3"
        clip = self.base.parent / name
        clip.parent.mkdir(parents=True)
        clip.write_bytes(self.audio)
        write(
            self.base,
            {
                "schemaVersion": v4.BASE_SCHEMA,
                "items": [
                    {"request": self.req, "downloadStatus": "MISSING"},
                    {
                        "request": self.existing,
                        "downloadStatus": "DOWNLOADED",
                        "file": name,
                        "sha256": self.sha,
                        "pipelineVersion": 1,
                    },
                ],
            },
        )

    def wanted(self):
        return v4.requests_by_form(v4.base_items(self.base), {"说话": ["說話"]})

    def test_missing_only_and_alias(self):
        self.assertEqual(set(self.wanted()), {"说话", "說話"})
        self.assertNotIn("书", self.wanted())

    def test_kaikki_accepts_explicit_mandarin_without_standard_or_mp3(self):
        source = self.root / "words.jsonl"
        write(
            source,
            {
                "word": "說話",
                "lang_code": "zh",
                "sounds": [
                    {"zh_pron": "shuōhuà", "tags": ["Mandarin", "Pinyin"]},
                    {"audio": "Zh-shuohua.ogg", "tags": ["Mandarin"]},
                    {"audio": "Yue-example.ogg", "tags": ["Cantonese"]},
                    {"audio": "wrong.wav", "tags": ["Mandarin", "Cantonese"]},
                ],
            },
        )
        hits = {}
        v4.scan_kaikki(source, self.wanted(), hits)
        candidates = list(hits["1"].values())
        self.assertEqual(len(candidates), 1)
        self.assertEqual(candidates[0]["title"], "File:Zh-shuohua.ogg")

    def test_kaikki_rejects_different_pinyin(self):
        source = self.root / "words.jsonl"
        write(
            source,
            {
                "word": "说话",
                "lang_code": "zh",
                "sounds": [
                    {"zh_pron": "shuòhuà", "tags": ["Mandarin", "Pinyin"]},
                    {"audio": "wrong.ogg", "tags": ["Mandarin"]},
                ],
            },
        )
        hits = {}
        v4.scan_kaikki(source, self.wanted(), hits)
        self.assertFalse(hits)

    def test_commons_probe_requires_exact_title_and_audio(self):
        payload = {
            "query": {
                "pages": [
                    {"title": "File:Zh-说话.ogg", "imageinfo": [{"mime": "audio/ogg"}]},
                    {
                        "title": "File:Zh-other.ogg",
                        "imageinfo": [{"mime": "audio/ogg"}],
                    },
                    {"title": "File:Zh-說話.wav", "imageinfo": [{"mime": "image/png"}]},
                ]
            }
        }
        hits = {}
        with patch.object(v4.v3, "request_json", return_value=payload):
            v4.probe_commons(None, self.wanted(), hits)
        self.assertEqual(len(hits["1"]), 1)

    def test_shtooka_metadata_and_sinodex_exact_filename(self):
        pack = self.root / "pack"
        pack.mkdir()
        file = pack / "說話.mp3"
        file.write_bytes(self.audio)
        hits = {}
        with patch.object(
            v4,
            "pack_tags",
            return_value={
                "SWAC_LANG": "cmn",
                "SWAC_TEXT": "說話",
                "SWAC_SPEAKER_NAME": "speaker",
            },
        ):
            v4.scan_pack(pack, "SHTOOKA", self.wanted(), hits)
        self.assertEqual(len(hits["1"]), 1)
        hits = {}
        with patch.object(v4, "pack_tags", return_value={}):
            v4.scan_pack(pack, "SINODEX", self.wanted(), hits)
        self.assertEqual(len(hits["1"]), 1)
        self.assertEqual(list(hits["1"].values())[0]["rightsStatus"], "PENDING_REVIEW")

    def test_merge_keeps_base_and_checks_fingerprint(self):
        supplement = self.root / "v4" / "manifest.json"
        name = "clips/" + "b" * 64 + ".mp3"
        clip = supplement.parent / name
        clip.parent.mkdir(parents=True)
        clip.write_bytes(self.audio)
        data = {
            "schemaVersion": v4.SCHEMA,
            "baseSha256": v4.digest(self.base),
            "items": [
                {
                    "request": self.req,
                    "downloadStatus": "DOWNLOADED",
                    "file": name,
                    "sha256": self.sha,
                }
            ],
        }
        write(supplement, data)
        before = self.base.read_bytes()
        output = self.root / "merged"
        v4.merge(self.base, supplement, output)
        result = v4.v3.read(output / "manifest.json")
        self.assertEqual(result["downloaded"], 2)
        self.assertEqual(len(list((output / "clips").glob("*.mp3"))), 1)
        self.assertEqual(self.base.read_bytes(), before)
        self.assertFalse(result["publicationApproved"])
        data["baseSha256"] = "bad"
        write(supplement, data)
        with self.assertRaises(ValueError):
            v4.merge(self.base, supplement, self.root / "bad")

    def test_filename_validation(self):
        self.assertTrue(v4.filename_ok("Zh-說話.ogg"))
        self.assertFalse(v4.filename_ok("../test.wav"))
        self.assertFalse(v4.filename_ok("test|other.wav"))
        self.assertFalse(v4.filename_ok("test.jpg"))


if __name__ == "__main__":
    unittest.main()
