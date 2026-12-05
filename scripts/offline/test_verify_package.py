import json
import struct
import subprocess
import sys
import tempfile
import unittest
import uuid
import warnings
import zipfile
from pathlib import Path

from verify_package import digest, verify


def archive(path, fault=None):
    word, char, level, release, package, asset, stroke = [
        str(uuid.uuid4()) for _ in range(7)
    ]
    audio, drawing = b"synthetic-audio", b'{"strokes":[],"medians":[]}'
    audio_path = f"media/{digest(audio)}.mp3"
    stroke_path = f"media/{digest(drawing)}.json"
    files = {
        "words.json": [{"id": word, "revisionNo": 1, "hanzi": "好好"}],
        "characters.json": [{"id": char, "revisionNo": 1, "hanzi": "好"}],
        "links.json": [
            {
                "wordId": word,
                "wordRevisionNo": 1,
                "characterId": char,
                "characterRevisionNo": 1,
                "position": i,
                "reading": "hǎo",
            }
            for i in range(2)
        ],
        "taxonomy.json": [{"levelId": level, "topics": [], "memberships": []}],
        "media-manifest.json": [
            {
                "entityType": "WORD",
                "entityId": word,
                "revisionNo": 1,
                "assetId": asset,
                "mediaType": "AUDIO",
                "isDefault": True,
                "format": "MP3",
                "sha256": digest(audio),
                "sizeBytes": len(audio),
                "path": audio_path,
            },
            {
                "entityType": "CHARACTER",
                "entityId": char,
                "revisionNo": 1,
                "assetId": stroke,
                "mediaType": "STROKE_DATA",
                "isDefault": False,
                "format": "HANZI_WRITER_JSON",
                "sha256": digest(drawing),
                "sizeBytes": len(drawing),
                "path": stroke_path,
            },
        ],
    }
    if fault == "revision":
        files["links.json"][0]["characterRevisionNo"] = 2
    if fault == "coverage":
        files["media-manifest.json"][0]["isDefault"] = False
    if fault == "position":
        files["links.json"][1]["position"] = 0
    files = {k: json.dumps(v, ensure_ascii=False).encode() for k, v in files.items()}
    files.update({audio_path: audio, stroke_path: drawing})
    manifest = {
        "schemaVersion": 1,
        "packageId": package,
        "levelId": level,
        "releaseId": release,
        "contentVersion": "fixture-1",
        "contentDigest": "a" * 64,
        "createdAt": "2026-12-06T00:00:00Z",
        "counts": {"words": 1, "characters": 1, "links": 2},
        "entries": [
            {
                "path": k,
                "format": "MP3"
                if k == audio_path
                else "HANZI_WRITER_JSON"
                if k == stroke_path
                else "JSON",
                "sizeBytes": len(v),
                "sha256": digest(v),
            }
            for k, v in sorted(files.items())
        ],
    }
    if fault == "date":
        manifest["createdAt"] = "NOT-A-DATE"
    if fault == "hash":
        files[audio_path] = b"x" * len(audio)
    with zipfile.ZipFile(path, "w") as z:
        z.writestr("manifest.json", json.dumps(manifest))
        for k, v in files.items():
            z.writestr(k, v)
        if fault == "traversal":
            z.writestr("../escape", b"x")
        if fault == "duplicate":
            with warnings.catch_warnings():
                warnings.simplefilter("ignore", UserWarning)
                z.writestr("words.json", files["words.json"])
    return digest(path.read_bytes())


class OfflineVerifierTest(unittest.TestCase):
    def test_verified_package(self):
        with tempfile.TemporaryDirectory() as root:
            path = Path(root) / "valid.zip"
            result = verify(path, archive(path))
            self.assertTrue(result["verified"])
            self.assertEqual(
                result["counts"], {"words": 1, "characters": 1, "links": 2}
            )

    def test_faults_fail_closed(self):
        for fault in (
            "revision",
            "coverage",
            "position",
            "hash",
            "traversal",
            "duplicate",
            "date",
        ):
            with self.subTest(fault=fault), tempfile.TemporaryDirectory() as root:
                path = Path(root) / "fault.zip"
                with self.assertRaises(ValueError):
                    verify(path, archive(path, fault))

    def test_malformed_compressed_entries_fail_closed(self):
        with tempfile.TemporaryDirectory() as root:
            path = Path(root) / "bad.zip"
            for fault in ("declared_size", "corrupt_deflate"):
                with self.subTest(fault=fault):
                    with zipfile.ZipFile(
                        path, "w", compression=zipfile.ZIP_DEFLATED
                    ) as z:
                        z.writestr("manifest.json", b"x" * 131072)
                        for name in (
                            "words",
                            "characters",
                            "links",
                            "taxonomy",
                            "media-manifest",
                        ):
                            z.writestr(name + ".json", "[]")
                    raw = bytearray(path.read_bytes())
                    central = raw.index(b"PK\x01\x02")
                    if fault == "declared_size":
                        struct.pack_into("<I", raw, 22, 10)
                        struct.pack_into("<I", raw, central + 24, 10)
                    else:
                        start = 30 + len("manifest.json")
                        raw[start] = 0xFF
                    path.write_bytes(raw)
                    result = subprocess.run(
                        [
                            sys.executable,
                            str(Path(__file__).with_name("verify_package.py")),
                            str(path),
                            "--sha256",
                            digest(raw),
                        ],
                        capture_output=True,
                        text=True,
                        timeout=10,
                    )
                    self.assertEqual(result.returncode, 2, result.stderr)
                    self.assertFalse(json.loads(result.stdout)["verified"])
                    self.assertNotIn("Traceback", result.stderr)

    def test_outer_checksum(self):
        with tempfile.TemporaryDirectory() as root:
            path = Path(root) / "valid.zip"
            archive(path)
            with self.assertRaises(ValueError):
                verify(path, "0" * 64)


if __name__ == "__main__":
    unittest.main()
