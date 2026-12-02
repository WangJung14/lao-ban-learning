import json
import tempfile
import unittest
from pathlib import Path

from laoban_pipeline.media.audio import native_v2 as v2


def entry():
    return {
        "word": "手機",
        "lang_code": "zh",
        "forms": [{"form": "手机", "tags": ["Simplified-Chinese"]}],
        "sounds": [
            {"zh_pron": "shǒujī", "tags": ["Mandarin", "Standard", "Pinyin"]},
            {
                "audio": "zh-shǒujī.ogg",
                "tags": ["Mandarin", "Standard"],
                "mp3_url": (
                    "https://upload.wikimedia.org/wikipedia/commons/transcoded/"
                    "a/ab/Zh-shǒujī.ogg/Zh-shǒujī.ogg.mp3"
                ),
            },
            {
                "audio": "Yue-test.ogg",
                "tags": ["Cantonese"],
                "mp3_url": "https://upload.wikimedia.org/wikipedia/commons/test.mp3",
            },
        ],
    }


class NativeV2Test(unittest.TestCase):
    def test_extract_alias_and_exclude_cantonese(self):
        rows = list(v2.extract(entry()))
        self.assertEqual({r[0] for r in rows}, {"手機", "手机"})
        self.assertTrue(all(r[2] == "shǒujī" for r in rows))

    def test_untrusted_url(self):
        self.assertFalse(
            v2.allowed_url(
                "https://upload.wikimedia.org.evil.test/wikipedia/commons/a.mp3"
            )
        )
        self.assertFalse(
            v2.allowed_url("http://upload.wikimedia.org/wikipedia/commons/a.mp3")
        )

    def test_matching_missing_only_and_tones(self):
        with tempfile.TemporaryDirectory() as d:
            p = Path(d)
            source = p / "source.jsonl"
            source.write_text(json.dumps(entry(), ensure_ascii=False), encoding="utf-8")
            catalog = p / "catalog.sqlite"
            v2.index(source, catalog)
            manifest = p / "v1" / "manifest.json"
            manifest.parent.mkdir()
            items = [
                {
                    "request": {"id": "1", "hanzi": "手机", "pinyin": "shǒu jī"},
                    "downloadStatus": "MISSING",
                },
                {
                    "request": {"id": "2", "hanzi": "手机", "pinyin": "shòujī"},
                    "downloadStatus": "FAILED",
                },
                {
                    "request": {"id": "3", "hanzi": "书", "pinyin": "shū"},
                    "downloadStatus": "DOWNLOADED",
                },
            ]
            manifest.write_text(
                json.dumps({"schemaVersion": "native-audio-1", "items": items}),
                encoding="utf-8",
            )
            before = manifest.read_bytes()
            result = v2.match(manifest, catalog, p / "v2")
            self.assertEqual(len(result["items"]), 2)
            self.assertEqual(
                result["items"][0]["candidates"][0]["matchType"],
                "HANZI_PINYIN_FILENAME",
            )
            self.assertFalse(result["items"][1]["candidates"])
            self.assertEqual(manifest.read_bytes(), before)
            self.assertFalse(result["publicationApproved"])

    def test_unknown_reading_never_exact(self):
        data = entry()
        data["sounds"][1]["audio"] = "zh-other.ogg"
        self.assertTrue(all(not row[2] for row in v2.extract(data)))

    def test_protect_v1_folder(self):
        with tempfile.TemporaryDirectory() as d:
            p = Path(d)
            self.assertEqual(
                v2.main(
                    [
                        "match",
                        "--v1",
                        str(p / "manifest.json"),
                        "--catalog",
                        str(p / "cat.sqlite"),
                        "--output",
                        str(p),
                    ]
                ),
                1,
            )
            with self.assertRaises(ValueError):
                v2.protect_inputs(p / "manifest.json", p / "cat.sqlite", p / "nested")


if __name__ == "__main__":
    unittest.main()
