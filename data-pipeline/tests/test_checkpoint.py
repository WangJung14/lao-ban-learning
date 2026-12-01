import tempfile
import unittest
from pathlib import Path
from unittest.mock import Mock

from laoban_pipeline.checkpoint import Checkpoint
from laoban_pipeline.client import UncertainRequest
from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.payloads import Batch
from laoban_pipeline.workflow import execute_run

ID = "00000000-0000-4000-8000-000000000001"
JOB = "00000000-0000-4000-8000-000000000002"


def job(status):
    return {
        "id": JOB,
        "actorId": ID,
        "draftId": ID,
        "status": status,
        "totalItems": 1,
        "validItems": 1,
        "invalidItems": 0,
        "committedItems": 1 if status == "COMPLETED" else 0,
    }


class CheckpointTests(unittest.TestCase):
    def test_resume_replays_identical_submission_then_skips_completed(self):
        client = Mock(base_url="http://localhost:8080", actor_id=ID)
        client.submit.side_effect = [UncertainRequest("lost response"), job("RECEIVED")]
        client.action.side_effect = [job("VALIDATED"), job("COMPLETED")]
        client.diagnostics.return_value = []
        approval = Mock(return_value=True)
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "checkpoint.sqlite"
            reports = Path(folder) / "reports"
            with Checkpoint(path) as store:
                run = store.create(
                    client.base_url,
                    ID,
                    ID,
                    ID,
                    "hash",
                    "prepared",
                    False,
                    [Batch(b"exact bytes", (("1", 1),))],
                )
                with self.assertRaises(UncertainRequest):
                    execute_run(client, store, run, approval, reports)
                with self.assertRaises(PipelineError):
                    with Checkpoint(path):
                        self.fail("Concurrent checkpoint opened")
            with Checkpoint(path) as store:
                self.assertEqual(
                    1, execute_run(client, store, store.get(run.id), approval, reports)
                )
                self.assertEqual(1, execute_run(client, store, run, approval, reports))
            self.assertEqual(2, client.submit.call_count)
            self.assertEqual(
                client.submit.call_args_list[0], client.submit.call_args_list[1]
            )
            self.assertEqual(2, client.action.call_count)
            approval.assert_called_once()

    def test_wrong_actor_cannot_resume(self):
        with tempfile.TemporaryDirectory() as folder:
            with Checkpoint(Path(folder) / "checkpoint.sqlite") as store:
                run = store.create(
                    "http://localhost",
                    ID,
                    ID,
                    ID,
                    "hash",
                    "prepared",
                    False,
                    [Batch(b"{}", (("1", 1),))],
                )
                client = Mock(base_url=run.base_url, actor_id=JOB)
                with self.assertRaises(PipelineError):
                    execute_run(client, store, run, Mock(), Path(folder))
                client.submit.assert_not_called()
