import tempfile
import unittest
from pathlib import Path
from unittest.mock import Mock, patch
from uuid import UUID

from laoban_pipeline.client import UncertainRequest
from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.media.hybrid.checkpoint import HybridCheckpoint
from laoban_pipeline.media.hybrid.review import apply_decision

ASSET = str(UUID(int=2))
ACTOR = str(UUID(int=3))


class HybridReviewTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.path = Path(temp.name).resolve() / "review.sqlite"
        self.client = Mock(actor_id=ACTOR)
        self.decision = {
            "sourceId": "001",
            "assetId": ASSET,
            "sha256": "a" * 64,
            "slot": "review",
            "decision": "APPROVED",
            "expectedRowVersion": 1,
            "reason": "Synthetic only | Evidence: fixture",
        }
        self.pending = {"rowVersion": 1, "reviewStatus": "PENDING_REVIEW"}
        self.approved = {
            "rowVersion": 2,
            "reviewStatus": "APPROVED",
            "reviewReason": self.decision["reason"],
            "reviewedBy": ACTOR,
        }

    def apply(self, snapshots):
        with HybridCheckpoint(self.path) as store:
            store.bind({"scope": "test"}, {"001": {"sha256": "a" * 64}})
            with patch(
                "laoban_pipeline.media.hybrid.review.asset_for_item",
                side_effect=snapshots,
            ):
                apply_decision(self.client, store, self.decision)

    def test_replay_verified_decision_without_new_write(self):
        self.apply([self.pending, self.approved])
        self.apply([self.approved])
        self.client.decide.assert_called_once()

    def test_lost_response_reconciled(self):
        self.client.decide.side_effect = UncertainRequest("lost")
        with self.assertRaises(UncertainRequest):
            self.apply([self.pending])
        self.apply([self.approved])
        self.client.decide.assert_called_once()

    def test_stale_or_different_actor_is_not_overwritten(self):
        with self.assertRaises(PipelineError):
            self.apply([{**self.approved, "reviewedBy": str(UUID(int=99))}])
        self.client.decide.assert_not_called()
