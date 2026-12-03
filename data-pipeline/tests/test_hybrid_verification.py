import tempfile
import unittest
from pathlib import Path
from unittest.mock import Mock, patch
from uuid import UUID

from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.media.hybrid.verification import checked_default, verify

ASSET = str(UUID(int=1))
WORD = str(UUID(int=2))
LEVEL = str(UUID(int=3))
DRAFT = str(UUID(int=4))


class HybridVerificationTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.client = Mock()
        self.client.asset.return_value = {
            "id": ASSET,
            "mediaType": "AUDIO",
            "status": "READY",
            "reviewStatus": "APPROVED",
            "rightsStatus": "CLEARED",
            "sourceType": "NATIVE",
            "sha256": "a" * 64,
            "sizeBytes": 3,
        }
        self.client.preview_hash.return_value = "a" * 64
        self.media = {"audio": [{"assetId": ASSET, "isDefault": True}]}
        self.plan = {
            "levelId": LEVEL,
            "draftId": DRAFT,
            "items": [{"sourceId": "001", "wordId": WORD}],
        }
        self.client.coverage.return_value = {
            "levelId": LEVEL,
            "draftId": DRAFT,
            "totalWords": 1,
            "wordsWithAudio": 1,
            "wordsWithDefaultAudio": 1,
            "wordsWithNativeDefault": 1,
            "wordsWithTtsDefault": 0,
            "wordsWithImages": 0,
            "totalLinkedCharacters": 0,
            "charactersWithStroke": 0,
            "charactersWithAudio": 0,
        }

    def test_default_checks_physical_bytes(self):
        self.assertEqual(checked_default(self.client, self.media), ("NATIVE", True))
        self.client.preview_hash.return_value = "b" * 64
        with self.assertRaises(PipelineError):
            checked_default(self.client, self.media)

    def test_restricted_default_not_counted(self):
        self.client.asset.return_value["rightsStatus"] = "RESTRICTED"
        self.assertEqual(checked_default(self.client, self.media), (None, False))
        self.client.preview_hash.assert_not_called()

    def test_coverage_requires_physical_and_metadata_agreement(self):
        store = Mock()
        store.require_run.return_value = str(UUID(int=5))
        with patch(
            "laoban_pipeline.media.hybrid.verification.inspect_item",
            return_value={
                "sourceId": "001",
                "status": "VERIFIED",
                "defaultVerified": True,
                "defaultType": "NATIVE",
            },
        ):
            report = verify(
                self.client, store, self.plan, {"001": {}}, self.root, self.root
            )
        self.assertTrue(report["fullAcceptance"])
        self.assertTrue((self.root / "coverage.json").exists())
        self.assertTrue((self.root / "failures.csv").exists())
        self.client.replace_audio.assert_not_called()
