import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import Mock
from uuid import UUID

from laoban_pipeline.client import ApiError, UncertainRequest
from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.media.hybrid.reconciliation import reconcile


def uid(number):
    return str(UUID(int=number))


class HybridReconciliationTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.path = Path(temp.name).resolve() / "mapping.json"
        self.actor, self.level, self.draft, self.word, self.job = (
            uid(n) for n in range(1, 6)
        )
        self.source = "synthetic-hsk"
        self.item = {
            "sourceId": "001",
            "sourceRow": 7,
            "hanzi": "行",
            "pinyin": "xíng",
        }
        self.validation = {
            "valid": True,
            "sourceChecksum": "a" * 64,
            "preparedChecksum": "b" * 64,
            "manifestChecksum": "c" * 64,
            "idMode": "raw",
            "totalVocabulary": 1,
            "items": [self.item],
        }
        self.mapping = {
            **self.item,
            "sourceName": self.source,
            "wordId": self.word,
            "revisionNo": 1,
            "importJobId": self.job,
            "rowNumber": 1,
        }
        self.export = {
            "schemaVersion": "source-mapping-1",
            "draftId": self.draft,
            "sourceChecksum": self.validation["sourceChecksum"],
            "preparedChecksum": self.validation["preparedChecksum"],
            "runId": uid(6),
            "count": 1,
            "items": [self.mapping],
        }
        self.current = {
            "id": self.word,
            "draftId": self.draft,
            "revisionNo": 4,
            "hanzi": "行",
            "pinyin": "xíng",
            "meaningVi": "Changed meaning",
        }
        self.client = Mock(base_url="http://127.0.0.1:8080", actor_id=self.actor)
        self.client.job.return_value = {
            "id": self.job,
            "draftId": self.draft,
            "sourceName": self.source,
            "status": "COMPLETED",
            "totalItems": 1,
            "committedItems": 1,
        }
        self.client.request.side_effect = [dict(self.mapping), self.current]

    def plan(self):
        self.path.write_text(json.dumps(self.export), encoding="utf-8")
        return reconcile(
            self.client,
            self.validation,
            self.path,
            self.source,
            self.level,
            self.draft,
        )

    def test_read_only_plan_preserves_source_and_current_revision(self):
        result = self.plan()
        self.assertTrue(result["valid"])
        self.assertEqual(result["mapped"], 1)
        self.assertEqual(result["items"][0]["originalRevisionNo"], 1)
        self.assertEqual(result["items"][0]["observedRevisionNo"], 4)
        self.assertEqual(result["items"][0]["sourceId"], "001")
        self.assertEqual(self.client.verify_target.call_count, 2)
        calls = self.client.request.call_args_list
        self.assertTrue(all(call.args[0] == "GET" for call in calls))
        self.assertEqual(calls[0].kwargs["params"]["sourceId"], "001")

    def test_changed_pinyin_is_conflict(self):
        self.current["pinyin"] = "háng"
        result = self.plan()
        self.assertFalse(result["valid"])
        self.assertEqual(result["mapped"], 0)

    def test_wrong_export_hash_stops_before_network(self):
        self.export["preparedChecksum"] = "z" * 64
        with self.assertRaises(PipelineError):
            self.plan()
        self.client.verify_target.assert_not_called()

    def test_mismatched_authoritative_mapping(self):
        self.client.request.side_effect = [
            {**self.mapping, "wordId": uid(99)},
        ]
        result = self.plan()
        self.assertFalse(result["valid"])
        self.assertEqual(self.client.request.call_count, 1)

    def test_missing_word_is_reported(self):
        self.client.request.side_effect = [dict(self.mapping), ApiError(404)]
        result = self.plan()
        self.assertFalse(result["valid"])
        self.assertEqual(result["errors"][0]["sourceId"], "001")

    def test_network_or_authorization_failure_stops(self):
        for exc in (UncertainRequest("network"), ApiError(403)):
            self.client.request.side_effect = exc
            with self.assertRaises(type(exc)):
                self.plan()

    def test_incomplete_import_job_stops_item(self):
        self.client.job.return_value["status"] = "RUNNING"
        result = self.plan()
        self.assertFalse(result["valid"])
        self.client.request.assert_not_called()

    def test_wrong_source_namespace_is_not_guessed(self):
        self.mapping["sourceName"] = "other"
        with self.assertRaises(PipelineError):
            self.plan()
        self.client.verify_target.assert_not_called()
