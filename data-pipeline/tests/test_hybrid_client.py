import hashlib
import unittest
from uuid import UUID

import httpx

from laoban_pipeline.client import ApiError, UncertainRequest
from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.media.hybrid.client import MediaClient

ID = str(UUID(int=1))


class HybridClientTests(unittest.TestCase):
    def client(self, handler):
        client = MediaClient("http://127.0.0.1:8080", httpx.MockTransport(handler))
        self.addCleanup(client.close)
        client._access_token = "synthetic-token"
        return client

    def test_initialize_accepts_create_and_replay(self):
        for status in (200, 201):

            def handler(request):
                self.assertEqual(request.headers["Idempotency-Key"], ID)
                self.assertEqual(request.method, "POST")
                return httpx.Response(status, json={"id": ID})

            self.assertEqual(self.client(handler).initialize({}, ID)["id"], ID)

    def test_stage_timeout_is_not_replayed(self):
        calls = []

        def handler(request):
            calls.append(request)
            self.assertEqual(
                request.headers["Content-Type"], "application/octet-stream"
            )
            raise httpx.ReadTimeout("synthetic")

        with self.assertRaises(UncertainRequest):
            self.client(handler).stage(ID, b"x")
        self.assertEqual(len(calls), 1)

    def test_preview_hash_and_bounds(self):
        raw = b"audio"
        client = self.client(
            lambda request: httpx.Response(
                200, content=raw, headers={"Content-Type": "audio/mpeg"}
            )
        )
        self.assertEqual(
            client.preview_hash(ID, len(raw)), hashlib.sha256(raw).hexdigest()
        )
        with self.assertRaises(PipelineError):
            client.preview_hash(ID, 1)

    def test_preview_rejects_json_error(self):
        client = self.client(lambda request: httpx.Response(403, json={}))
        with self.assertRaises(ApiError):
            client.preview_hash(ID, 1)
