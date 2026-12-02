"""Native catalog regression tests use synthetic metadata, not external audio."""

import tempfile
import unittest
from contextlib import closing
from pathlib import Path

from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.media.audio.models import AudioRequest
from laoban_pipeline.media.audio.native import (
    REVISION,
    TREES,
    candidates,
    catalog,
    git_blob_hash,
    parse_tree,
    single_pinyin,
)


class NativeAudioTest(unittest.TestCase):
    def test_tone_normalization(self):
        for value, expected in [
            ("mǎ", "ma3"),
            ("mā", "ma1"),
            ("ma", "ma5"),
            ("ma0", "ma5"),
            ("nǚ", "nv3"),
            ("nu:3", "nv3"),
            ("nǐ hǎo", None),
        ]:
            self.assertEqual(single_pinyin(value), expected)

    def test_match_never_substitutes_tone(self):
        with tempfile.TemporaryDirectory() as folder:
            with closing(catalog(Path(folder) / "catalog.sqlite")) as db:
                db.executemany(
                    "INSERT INTO native_audio VALUES (?, ?, ?, ?, ?, ?)",
                    [
                        ("syllabs", "ma1", "cmn-ma1.mp3", "a" * 40, 20, REVISION),
                        ("syllabs", "ma3", "cmn-ma3.mp3", "b" * 40, 20, REVISION),
                        ("hsk", "马", "cmn-马.mp3", "c" * 40, 20, REVISION),
                    ],
                )
                hits = candidates(db, AudioRequest("1", "马", "mǎ"))
                self.assertEqual(
                    [h["matchType"] for h in hits],
                    ["SYLLABLE_PINYIN", "HANZI_ONLY"],
                )
                self.assertEqual(hits[0]["filename"], "cmn-ma3.mp3")
                self.assertEqual(candidates(db, AudioRequest("2", "吗", "ma")), [])
                self.assertEqual(candidates(db, AudioRequest("3", "妈妈", "māma")), [])

    def test_tree_rejects_truncated(self):
        with self.assertRaises(PipelineError):
            parse_tree("hsk", {"sha": TREES["hsk"], "truncated": True})

    def test_git_blob_identity(self):
        self.assertEqual(
            git_blob_hash(b"hello\n"), "ce013625030ba8dba906f756967f9e9ca394464a"
        )
