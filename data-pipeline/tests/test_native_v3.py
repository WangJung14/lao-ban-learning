import hashlib
import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from laoban_pipeline.media.audio import native_v3 as v3


def write(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, ensure_ascii=False), encoding="utf-8")


def request(ident, hanzi):
    return {"id": ident, "hanzi": hanzi, "pinyin": "test"}


def item(req, status):
    return {"request": req, "downloadStatus": status}


class NativeV3Test(unittest.TestCase):
    def test_title_and_language(self):
        self.assertEqual(
            v3.parse_title("File:LL-Q9192 (cmn)-A-B-手機.wav"),
            {
                "title": "File:LL-Q9192 (cmn)-A-B-手機.wav",
                "speaker": "A-B",
                "word": "手機",
            },
        )
        self.assertIsNone(v3.parse_title("File:LL-Q9186 (yue)-A-手機.wav"))
        self.assertIsNone(v3.parse_title("File:LL-Q9192 (cmn)-A-手機.jpg"))

    def test_commons_original_url_normalizes_and_rebuilds(self):
        title = "File:LL-Q150 (cmn)-A-手機.wav"
        filename = "LL-Q150_(cmn)-A-手機.wav"
        bucket = hashlib.md5(filename.encode(), usedforsecurity=False).hexdigest()
        expected = (
            f"https://upload.wikimedia.org/wikipedia/commons/{bucket[0]}/{bucket[:2]}/"
            "LL-Q150_%28cmn%29-A-%E6%89%8B%E6%A9%9F.wav"
        )
        for url in (
            expected,
            expected.removeprefix("https:"),
            expected + "?download=1",
        ):
            with self.subTest(url=url):
                self.assertEqual(v3.commons_original_url(title, url), (expected, False))
        for url in ("https://example.org/test.wav", None, expected + "/wrong"):
            with self.subTest(url=url):
                self.assertEqual(v3.commons_original_url(title, url), (expected, True))
        with self.assertRaises(ValueError):
            v3.commons_original_url("File:LL-Q150 (yue)-A-手機.wav", expected)
        with self.assertRaises(ValueError):
            v3.commons_original_url("File:LL-Q150 (cmn)-A-../手機.wav", expected)

    def test_audio_info_uses_verified_title_not_untrusted_url(self):
        title = "File:LL-Q9192 (cmn)-A-手機.wav"
        response = {
            "query": {
                "pages": [
                    {
                        "title": title,
                        "imageinfo": [
                            {
                                "url": "https://example.org/incorrect.wav",
                                "size": 100,
                                "mime": "audio/wav",
                                "sha1": "a" * 40,
                                "extmetadata": {
                                    "LicenseShortName": {"value": "CC0"},
                                    "LicenseUrl": {
                                        "value": "https://creativecommons.org/publicdomain/zero/1.0/"
                                    },
                                },
                            }
                        ],
                    }
                ]
            },
        }
        with patch.object(v3, "request_json", return_value=response):
            url, size, sha, meta = v3.audio_info(None, v3.parse_title(title))
        self.assertTrue(
            url.startswith("https://upload.wikimedia.org/wikipedia/commons/")
        )
        self.assertEqual((size, sha), (100, "a" * 40))
        self.assertTrue(meta["urlReconstructed"])

    def manifests(self, root):
        paths = [root / name / "manifest.json" for name in ("v1", "v2", "v3")]
        requests = [request("1", "書"), request("2", "北京"), request("3", "手机")]
        audio = b"synthetic fixture, not a real recording"
        sha = hashlib.sha256(audio).hexdigest()
        filename = "clips/" + "a" * 40 + ".mp3"
        for path in paths[:2]:
            clip = path.parent / filename
            clip.parent.mkdir(parents=True)
            clip.write_bytes(audio)
        first = {**item(requests[0], "DOWNLOADED"), "file": filename, "sha256": sha}
        second = {**item(requests[1], "DOWNLOADED"), "file": filename, "sha256": sha}
        write(
            paths[0],
            {
                "schemaVersion": v3.SCHEMAS[0],
                "items": [
                    first,
                    item(requests[1], "MISSING"),
                    item(requests[2], "MISSING"),
                ],
            },
        )
        write(
            paths[1],
            {
                "schemaVersion": v3.SCHEMAS[1],
                "v1Sha256": v3.digest(paths[0]),
                "items": [second, item(requests[2], "MISSING")],
            },
        )
        write(
            paths[2],
            {
                "schemaVersion": v3.SCHEMAS[2],
                "v1Sha256": v3.digest(paths[0]),
                "v2Sha256": v3.digest(paths[1]),
                "items": [item(requests[2], "MISSING")],
            },
        )
        return paths

    def test_index_pagination(self):
        with tempfile.TemporaryDirectory() as temp:
            target = Path(temp) / "index.json"
            first = {
                "query": {
                    "categorymembers": [{"title": "File:LL-Q9192 (cmn)-A-手機.wav"}]
                },
                "continue": {"cmcontinue": "next", "continue": "-||"},
            }
            second = {
                "query": {
                    "categorymembers": [{"title": "File:LL-Q9192 (cmn)-B-手機.wav"}]
                }
            }
            with patch.object(v3, "request_json", side_effect=[first, second]):
                v3.index(None, target)
            self.assertEqual(len(v3.read(target)["items"]), 2)

    def test_only_missing_and_alias(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            paths = self.manifests(root)
            catalog = root / "catalog.json"
            title = "File:LL-Q9192 (cmn)-A-手機.wav"
            write(
                catalog,
                {
                    "schemaVersion": "lingua-libre-index-1",
                    "items": [{"title": title}, {"title": title}],
                },
            )
            result = v3.match(paths[:2], catalog, root / "out", {"手机": ["手機"]})
            self.assertEqual(len(result["items"]), 1)
            self.assertEqual(result["items"][0]["request"]["id"], "3")
            candidates = result["items"][0]["candidates"]
            self.assertEqual(len(candidates), 1)
            self.assertEqual(candidates[0]["matchType"], "ALIAS_HANZI_ONLY")

    def test_build_aliases_from_existing_kaikki(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            paths = self.manifests(root)
            source = root / "kaikki.jsonl"
            write(
                source,
                {
                    "word": "手機",
                    "lang_code": "zh",
                    "forms": [{"form": "手机", "tags": ["Simplified-Chinese"]}],
                },
            )
            output = root / "aliases.json"
            v3.build_aliases(paths[:2], source, output)
            self.assertEqual(v3.read(output), {"手机": ["手機"]})

    def test_merge_preserves_versions_and_deduplicates(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            paths = self.manifests(root)
            before = [p.read_bytes() for p in paths]
            out = root / "merged"
            v3.merge(paths, out)
            result = v3.read(out / "manifest.json")
            self.assertEqual(result["downloaded"], 2)
            self.assertEqual(result["missing"], 1)
            self.assertEqual(len(list((out / "clips").glob("*.mp3"))), 1)
            self.assertEqual([p.read_bytes() for p in paths], before)
            self.assertFalse(result["publicationApproved"])
            with self.assertRaises(ValueError):
                v3.merge(paths, paths[0].parent)

    def test_merge_rejects_changed_input(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            paths = self.manifests(root)
            paths[1].write_text("{}", encoding="utf-8")
            with self.assertRaises(ValueError):
                v3.merge(paths, root / "merged")


if __name__ == "__main__":
    unittest.main()
