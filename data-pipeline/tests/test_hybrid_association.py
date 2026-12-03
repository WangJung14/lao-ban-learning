import tempfile
import unittest
from pathlib import Path
from unittest.mock import Mock, patch
from uuid import UUID

from laoban_pipeline.client import UncertainRequest
from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.media.hybrid.association import associate_item, desired_audio
from laoban_pipeline.media.hybrid.checkpoint import HybridCheckpoint

MANUAL = str(UUID(int=1))
INCOMING = str(UUID(int=2))
WORD = str(UUID(int=3))
DRAFT = str(UUID(int=4))


class HybridAssociationTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.path = Path(temp.name).resolve() / "association.sqlite"
        self.client = Mock()
        self.item = {"sourceId": "001", "wordId": WORD, "hanzi": "你", "pinyin": "nǐ"}
        self.incoming = {
            "id": INCOMING,
            "status": "READY",
            "reviewStatus": "APPROVED",
            "rightsStatus": "CLEARED",
        }
        self.client.asset.return_value = {
            **self.incoming,
            "id": MANUAL,
            "mediaType": "AUDIO",
        }
        self.manual = {
            "assetId": MANUAL,
            "reading": "nǐ",
            "locale": "cmn",
            "isDefault": True,
        }
        self.before = {"revision": 1, "audio": [self.manual], "images": []}
        self.after = {
            "revision": 2,
            "audio": desired_audio([self.manual], INCOMING, "nǐ"),
            "images": [],
        }

    def run_item(self, snapshots):
        with HybridCheckpoint(self.path) as store:
            store.bind({"scope": "test"}, {"001": {"sha256": "a" * 64}})
            with (
                patch(
                    "laoban_pipeline.media.hybrid.association.asset_for_item",
                    return_value=self.incoming,
                ),
                patch(
                    "laoban_pipeline.media.hybrid.association.snapshot",
                    side_effect=snapshots,
                ),
                patch(
                    "laoban_pipeline.media.hybrid.association.require_existing_eligible"
                ),
            ):
                return associate_item(self.client, store, self.item, DRAFT)

    def test_preserves_manual_default_and_replays_noop(self):
        self.assertEqual(self.run_item([self.before, self.after]), "VERIFIED")
        self.assertEqual(self.run_item([self.after]), "VERIFIED")
        self.client.replace_audio.assert_called_once_with(
            WORD, DRAFT, 1, self.after["audio"]
        )
        self.assertTrue(self.after["audio"][0]["isDefault"])
        self.assertFalse(self.after["audio"][1]["isDefault"])

    def test_lost_response_is_reconciled_without_rewrite(self):
        self.client.replace_audio.side_effect = UncertainRequest("lost")
        with self.assertRaises(UncertainRequest):
            self.run_item([self.before])
        self.assertEqual(self.run_item([self.after]), "VERIFIED")
        self.client.replace_audio.assert_called_once()

    def test_concurrent_revision_conflict_does_not_overwrite(self):
        self.client.replace_audio.side_effect = UncertainRequest("lost")
        with self.assertRaises(UncertainRequest):
            self.run_item([self.before])
        with self.assertRaises(PipelineError):
            self.run_item([{**self.before, "revision": 2}])
        self.client.replace_audio.assert_called_once()

    def test_pending_asset_never_writes(self):
        self.incoming["reviewStatus"] = "PENDING_REVIEW"
        self.assertEqual(self.run_item([]), "PENDING_OR_RESTRICTED")
        self.client.replace_audio.assert_not_called()

    def test_existing_default_unchanged_and_empty_slot_defaults(self):
        self.assertTrue(desired_audio([], INCOMING, "nǐ")[0]["isDefault"])
        self.assertEqual(desired_audio([self.manual], MANUAL, "nǐ"), [self.manual])
