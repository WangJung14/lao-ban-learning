"""Targeted independent-audit follow-up regression coverage."""

import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import Mock, patch
from uuid import UUID

import httpx

from laoban_pipeline.client import ApiError, BackendClient, UncertainRequest
from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.media.hybrid.association import associate
from laoban_pipeline.media.hybrid.checkpoint import HybridCheckpoint
from laoban_pipeline.media.hybrid.client import MediaClient
from laoban_pipeline.media.hybrid.review import load_decisions, review_apply

ASSET = str(UUID(int=1))
PLAN = {
    "levelId": str(UUID(int=2)),
    "draftId": str(UUID(int=3)),
    "items": [{"sourceId": ident} for ident in ("001", "002", "003")],
}


class HybridFollowUpTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name).resolve()
        self.path = self.root / "hybrid.sqlite"
        self.report = self.root / "report.json"
        self.client = Mock()

    def bind(self, store):
        return store.bind(
            {"scope": "test"},
            {row["sourceId"]: {"sha256": "a" * 64} for row in PLAN["items"]},
        )

    def test_login_and_preview_diagnostics_do_not_leak_secrets(self):
        transport = httpx.MockTransport(
            lambda request: httpx.Response(401, json={"secret": "private-body"})
        )
        with BackendClient("http://localhost:8080", transport) as client:
            with self.assertRaisesRegex(ApiError, r"401 \(POST /api/v1/auth/login\)"):
                client.login("admin@example.test", "private-password")
        with MediaClient(
            "http://localhost:8080",
            httpx.MockTransport(lambda request: httpx.Response(403)),
        ) as client:
            client._access_token = "private-token"
            with self.assertRaises(ApiError) as error:
                client.preview_hash(ASSET, 3)
            self.assertIn(
                f"GET /api/v1/admin/media/{ASSET}/preview", str(error.exception)
            )
            self.assertNotIn("private-token", str(error.exception))
        error = ApiError(409, "PUT", "/api/v1/admin/words?token=private")
        self.assertEqual(
            str(error), "Backend returned HTTP 409 (PUT /api/v1/admin/words)"
        )

    def test_explicit_checkpoint_error_is_preserved(self):
        with self.assertRaisesRegex(PipelineError, "requires .sqlite extension"):
            with HybridCheckpoint(self.root / "wrong.db"):
                self.fail("Invalid checkpoint opened")

    def test_review_combined_length_error_identifies_field(self):
        with HybridCheckpoint(self.path) as store:
            run = self.bind(store)
            store.verified_asset("001", ASSET)
            path = self.root / "decisions.json"
            path.write_text(
                json.dumps(
                    {
                        "schemaVersion": "hybrid-review-decisions-1",
                        "runId": run,
                        "items": [
                            {
                                "sourceId": "001",
                                "assetId": ASSET,
                                "sha256": "a" * 64,
                                "slot": "review",
                                "decision": "APPROVED",
                                "expectedRowVersion": 1,
                                "reason": "a" * 300,
                                "evidence": "b" * 300,
                            }
                        ],
                    }
                ),
                encoding="utf-8",
            )
            with self.assertRaisesRegex(
                PipelineError, "combined review reason and evidence"
            ):
                load_decisions(store, path)

    def test_review_partial_report_and_successful_replay(self):
        rows = [
            {"sourceId": item["sourceId"], "slot": "review"} for item in PLAN["items"]
        ]
        module = "laoban_pipeline.media.hybrid.review"
        with HybridCheckpoint(self.path) as store:
            self.bind(store)
            with (
                patch(module + ".load_decisions", return_value=rows),
                patch(
                    module + ".apply_decision",
                    side_effect=[None, UncertainRequest("lost")],
                ),
            ):
                with self.assertRaises(UncertainRequest):
                    review_apply(
                        self.client,
                        store,
                        PLAN,
                        self.root / "decisions.json",
                        report_path=self.report,
                    )
            result = json.loads(self.report.read_text(encoding="utf-8"))
            self.assertFalse(result["completed"])
            self.assertEqual(result["decisionsVerified"], 1)
            self.assertEqual(result["notAttempted"], 1)
            self.assertEqual(result["items"][1]["sourceId"], "002")
            self.assertEqual(result["items"][1]["status"], "UNVERIFIED")
            self.assertEqual(store.item("002")["error"], "Review: lost")
            with (
                patch(module + ".load_decisions", return_value=rows),
                patch(module + ".apply_decision"),
            ):
                result = review_apply(
                    self.client,
                    store,
                    PLAN,
                    self.root / "decisions.json",
                    report_path=self.report,
                )
            self.assertTrue(result["completed"])
            self.assertEqual(result["decisionsVerified"], 3)
            self.assertIsNone(store.item("002")["error"])

    def test_association_partial_report_on_target_failure(self):
        module = "laoban_pipeline.media.hybrid.association"
        self.client.verify_target.side_effect = [None, PipelineError("draft changed")]
        with HybridCheckpoint(self.path) as store:
            self.bind(store)
            with patch(module + ".associate_item", return_value="VERIFIED") as apply:
                with self.assertRaisesRegex(PipelineError, "draft changed"):
                    associate(self.client, store, PLAN, report_path=self.report)
            self.assertEqual(apply.call_count, 1)
            self.assertEqual(store.item("002")["error"], "draft changed")
        result = json.loads(self.report.read_text(encoding="utf-8"))
        self.assertFalse(result["completed"])
        self.assertEqual(result["verified"], 1)
        self.assertEqual(result["notAttempted"], 1)
        self.assertEqual(result["items"][1]["sourceId"], "002")
        self.assertEqual(result["items"][1]["status"], "UNVERIFIED")

    def test_association_interrupt_emits_partial_report(self):
        module = "laoban_pipeline.media.hybrid.association"
        with HybridCheckpoint(self.path) as store:
            self.bind(store)
            with patch(module + ".associate_item", side_effect=KeyboardInterrupt):
                with self.assertRaises(KeyboardInterrupt):
                    associate(self.client, store, PLAN, report_path=self.report)
        result = json.loads(self.report.read_text(encoding="utf-8"))
        self.assertFalse(result["completed"])
        self.assertEqual(result["verified"], 0)
        self.assertEqual(result["notAttempted"], 2)
        self.assertEqual(result["items"][0]["status"], "UNVERIFIED")
