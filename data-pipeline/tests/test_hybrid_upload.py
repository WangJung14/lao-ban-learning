import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import Mock
from uuid import UUID

from laoban_pipeline.client import UncertainRequest
from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.media.hybrid.checkpoint import HybridCheckpoint
from laoban_pipeline.media.hybrid.upload import (
    bind_manifest_scope,
    declarations,
    run_identity,
    same_declaration,
    upload_item,
)

UPLOAD = str(UUID(int=1))
ASSET = str(UUID(int=2))
OBJECT = str(UUID(int=3))
DECLARATION = {
    "format": "MP3",
    "sizeBytes": 3,
    "sha256": "a" * 64,
    "sourceType": "NATIVE",
    "provider": "AUDIO_CMN",
    "sourceReference": "synthetic",
    "licenseReference": "synthetic",
    "provenance": {},
}


def upload(status):
    return {
        "id": UPLOAD,
        "status": status,
        "format": "MP3",
        "sizeBytes": 3,
        "sha256": DECLARATION["sha256"],
        "assetId": ASSET if status == "COMPLETED" else None,
    }


class HybridUploadTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.path = Path(temp.name).resolve() / "hybrid.sqlite"
        self.client = Mock()
        self.client.assets_by_digest.return_value = []
        self.client.initialize.return_value = upload("INITIATED")
        self.client.stage.return_value = upload("UPLOADED")
        self.client.complete.return_value = upload("COMPLETED")
        self.client.asset.return_value = {
            **DECLARATION,
            "id": ASSET,
            "objectId": OBJECT,
            "mediaType": "AUDIO",
            "status": "READY",
        }
        self.client.preview_hash.return_value = DECLARATION["sha256"]

    def run_item(self, *, retry=False):
        with HybridCheckpoint(self.path) as store:
            store.bind({"scope": "test"}, {"001": DECLARATION})
            upload_item(
                self.client, store, "001", DECLARATION, b"abc", retry_terminal=retry
            )
            return store.item("001")

    def test_storage_permission_is_explicit_and_bound_to_hash(self):
        item = {
            "sourceId": "001",
            "sha256": "a" * 64,
            "sizeBytes": 3,
            "sourceType": "NATIVE",
            "hanzi": "你",
            "pinyin": "nǐ",
            "selected": {"provider": "AUDIO_CMN", "blob": "b" * 40},
            "sourceMetadata": {},
        }
        plan = {
            "valid": True,
            "sourceName": "synthetic",
            "manifestChecksum": "c" * 64,
            "items": [item],
        }
        permission = {
            "sourceId": "001",
            "sha256": item["sha256"],
            "allowStorage": False,
            "licenseReference": "",
            "evidence": "",
        }
        document = {
            "schemaVersion": "hybrid-storage-authorization-1",
            "manifestChecksum": plan["manifestChecksum"],
            "items": [permission],
        }
        path = self.path.parent / "permissions.json"
        path.write_text(json.dumps(document), encoding="utf-8")
        with self.assertRaises(PipelineError):
            declarations(plan, path)
        permission.update(
            allowStorage=True,
            licenseReference="internal-fixture",
            evidence="Generated locally",
        )
        path.write_text(json.dumps(document), encoding="utf-8")
        declaration = declarations(plan, path)["001"]
        self.assertEqual(declaration["sha256"], item["sha256"])
        self.assertNotIn("reviewStatus", declaration)
        permission["sha256"] = "d" * 64
        path.write_text(json.dumps(document), encoding="utf-8")
        with self.assertRaises(PipelineError):
            declarations(plan, path)

    def test_manifest_declaration_and_legacy_scope_expansion(self):
        item = {
            "sourceId": "001",
            "sha256": "a" * 64,
            "sizeBytes": 3,
            "sourceType": "NATIVE",
            "hanzi": "你",
            "pinyin": "nǐ",
            "selected": {"provider": "AUDIO_CMN", "blob": "b" * 40},
            "sourceMetadata": {},
            "wordId": "word",
            "importJobId": "job",
            "originalRevisionNo": 1,
        }
        plan = {
            "valid": True,
            "sourceName": "synthetic",
            "manifestChecksum": "c" * 64,
            "items": [item, {**item, "sourceId": "002", "wordId": "word2"}],
            **{
                key: "fixture"
                for key in (
                    "backend",
                    "actorId",
                    "levelId",
                    "draftId",
                    "vocabularyRunId",
                    "mappingChecksum",
                    "preparedChecksum",
                    "sourceChecksum",
                    "idMode",
                )
            },
        }
        automatic = declarations(plan)
        self.assertEqual(
            automatic["001"]["licenseReference"], "Not recorded in source metadata"
        )
        legacy = {
            **automatic["001"],
            "licenseReference": "old note",
            "provenance": {
                **automatic["001"]["provenance"],
                "storageEvidence": "old evidence",
            },
        }
        with HybridCheckpoint(self.path) as store:
            run = store.bind(run_identity(plan), {"001": legacy})
            store.verified_asset("001", ASSET)
            self.assertEqual(bind_manifest_scope(store, plan), {"001": legacy})
            expanded = bind_manifest_scope(store, plan, expand=True)
            self.assertEqual(set(expanded), {"001", "002"})
            self.assertEqual(expanded["001"], legacy)
            self.assertEqual(store.item("001")["asset_id"], ASSET)
            self.assertEqual(store.require_run(), run)
            self.assertEqual(bind_manifest_scope(store, plan), expanded)

    def test_provenance_boolean_is_not_json_number(self):
        asset = {
            **DECLARATION,
            "mediaType": "AUDIO",
            "provenance": {"synthetic": True},
        }
        self.assertFalse(
            same_declaration(asset, {**DECLARATION, "provenance": {"synthetic": 1}})
        )

    def test_success_and_replay_does_not_write(self):
        self.assertEqual(self.run_item()["asset_id"], ASSET)
        self.assertEqual(self.run_item()["asset_id"], ASSET)
        self.client.initialize.assert_called_once()
        self.client.stage.assert_called_once()
        self.client.complete.assert_called_once()

    def test_lost_initialize_replays_same_key(self):
        self.client.initialize.side_effect = [
            UncertainRequest("lost"),
            upload("INITIATED"),
        ]
        with self.assertRaises(UncertainRequest):
            self.run_item()
        self.assertEqual(self.run_item()["asset_id"], ASSET)
        calls = self.client.initialize.call_args_list
        self.assertEqual(calls[0].args, calls[1].args)

    def test_lost_complete_reconciles_without_new_asset(self):
        self.client.complete.side_effect = UncertainRequest("lost")
        with self.assertRaises(UncertainRequest):
            self.run_item()
        self.client.upload.return_value = upload("COMPLETED")
        self.assertEqual(self.run_item()["asset_id"], ASSET)
        self.client.complete.assert_called_once()
        self.client.initialize.assert_called_once()

    def test_lost_stage_reconciles_and_restages(self):
        self.client.stage.side_effect = [UncertainRequest("lost"), upload("UPLOADED")]
        with self.assertRaises(UncertainRequest):
            self.run_item()
        self.client.upload.return_value = upload("UPLOADED")
        self.assertEqual(self.run_item()["asset_id"], ASSET)
        self.client.initialize.assert_called_once()
        self.assertEqual(self.client.stage.call_count, 2)

    def test_matching_asset_reused_but_multiple_are_conflict(self):
        asset = self.client.asset.return_value
        self.client.assets_by_digest.return_value = [asset, asset]
        with self.assertRaises(PipelineError):
            self.run_item()
        self.client.assets_by_digest.return_value = [asset]
        self.assertEqual(self.run_item()["asset_id"], ASSET)
        self.client.initialize.assert_not_called()

    def test_preview_failure_does_not_mark_asset_verified(self):
        self.client.preview_hash.return_value = "b" * 64
        with self.assertRaises(PipelineError):
            self.run_item()
        with HybridCheckpoint(self.path) as store:
            self.assertIsNone(store.item("001")["asset_id"])
            self.assertEqual(store.item("001")["status"], "COMPLETED")
        self.client.preview_hash.return_value = DECLARATION["sha256"]
        self.client.upload.return_value = upload("COMPLETED")
        self.assertEqual(self.run_item()["asset_id"], ASSET)
        self.client.initialize.assert_called_once()
