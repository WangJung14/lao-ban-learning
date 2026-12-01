import json
import tempfile
import unittest
from pathlib import Path

from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.reader import read_dataset


class ReaderTests(unittest.TestCase):
    def test_source_ids_and_errors(self):
        row = {"id": 1, "hanzi": "你好", "pinyin": "nǐ hǎo", "meaning_vi": "Chào"}
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "source.json"
            path.write_text(json.dumps([row, row, {}]), encoding="utf-8-sig")
            dataset = read_dataset(path)
        self.assertEqual(1, len(dataset.records))
        self.assertEqual("1", dataset.records[0].source_id)
        self.assertEqual([2, 3], [issue.source_row for issue in dataset.diagnostics])

    def test_rejects_duplicate_json_keys(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "source.json"
            path.write_text('[{"id":1,"id":2}]', encoding="utf-8")
            with self.assertRaises(PipelineError):
                read_dataset(path)
