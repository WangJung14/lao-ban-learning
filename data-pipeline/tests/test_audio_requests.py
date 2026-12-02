import json
import tempfile
import unittest
from pathlib import Path

from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.media.audio.models import AudioRequest
from laoban_pipeline.media.audio.requests import read_requests


class AudioRequestTests(unittest.TestCase):
    def test_spike_has_fifty_unique_cases_and_explicit_polyphonic_readings(self):
        path = Path(__file__).parent / "fixtures" / "mandarin_tts_spike.json"
        requests = read_requests(path)
        self.assertEqual(50, len(requests))
        polyphonic = [r for r in requests if r.category == "polyphonic"]
        self.assertEqual(10, len(polyphonic))
        self.assertTrue(all(r.phonemes for r in polyphonic))
        readings = [r.phonemes for r in polyphonic if r.hanzi == "行"]
        self.assertEqual(2, len(set(readings)))

    def test_invalid_ids_and_duplicate_cases_fail(self):
        with self.assertRaises(PipelineError):
            AudioRequest("../bad", "你", "nǐ")
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "cases.json"
            row = {"id": "a", "hanzi": "行", "pinyin": "háng"}
            path.write_text(json.dumps([row, row]), encoding="utf-8")
            with self.assertRaises(PipelineError):
                read_requests(path)
