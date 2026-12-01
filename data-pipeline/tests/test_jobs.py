import unittest
from unittest.mock import Mock

from laoban_pipeline.client import UncertainRequest
from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.jobs import check_job, poll, transition

ID = "00000000-0000-4000-8000-000000000001"


def job(status, committed=0):
    return {
        "id": ID,
        "draftId": ID,
        "status": status,
        "totalItems": 2,
        "committedItems": committed,
    }


class JobTests(unittest.TestCase):
    def test_uncertain_apply_reconciles_with_get(self):
        client = Mock()
        client.action.side_effect = UncertainRequest("timeout")
        client.job.return_value = job("QUEUED")
        self.assertEqual("QUEUED", transition(client, ID, "apply")["status"])
        client.action.assert_called_once_with(ID, "apply")
        client.job.assert_called_once_with(ID)

    def test_poll_uses_confirmed_count(self):
        client = Mock()
        client.job.side_effect = [job("PROCESSING"), job("COMPLETED", 2)]
        result = poll(client, ID, lambda value: check_job(value, ID, 2), interval=0)
        self.assertEqual(2, result["committedItems"])
        with self.assertRaises(PipelineError):
            check_job(job("COMPLETED", 0), ID, 2)
