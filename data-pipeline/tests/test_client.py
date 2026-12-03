import json
import unittest

import httpx

from laoban_pipeline.client import BackendClient, UncertainRequest, local_url
from laoban_pipeline.dataset import PipelineError

ACTOR = "00000000-0000-4000-8000-000000000001"


class ClientTests(unittest.TestCase):
    def test_refresh_then_retry(self):
        calls = []

        def handler(request):
            calls.append(request.url.path)
            if request.url.path.endswith("/login"):
                return httpx.Response(200, json=tokens("old"))
            if request.url.path.endswith("/refresh"):
                self.assertEqual(
                    "refresh-old", json.loads(request.content)["refreshToken"]
                )
                return httpx.Response(200, json=tokens("new"))
            if request.headers["Authorization"] == "Bearer old":
                return httpx.Response(401)
            return httpx.Response(200, json={"id": ACTOR, "role": "ADMIN"})

        with BackendClient(
            "http://localhost:8080", httpx.MockTransport(handler)
        ) as client:
            client.login("admin@example.test", "test-password")
            self.assertEqual(ACTOR, client.actor_id)
        self.assertEqual(
            ["/api/v1/auth/login", "/api/v1/me", "/api/v1/auth/refresh", "/api/v1/me"],
            calls,
        )

    def test_write_timeout_not_retried(self):
        calls = []

        def handler(request):
            calls.append(request.url.path)
            if request.url.path.endswith("/login"):
                return httpx.Response(200, json=tokens("token"))
            if request.url.path.endswith("/me"):
                return httpx.Response(200, json={"id": ACTOR, "role": "ADMIN"})
            raise httpx.ReadTimeout("test")

        with BackendClient(
            "http://localhost:8080", httpx.MockTransport(handler)
        ) as client:
            client.login("admin@example.test", "test-password")
            with self.assertRaises(UncertainRequest):
                client.submit(b"{}", ACTOR)
        self.assertEqual(1, calls.count("/api/v1/admin/imports"))

    def test_disallows_nonlocal_and_credentials_in_url(self):
        for value in ("http://example.com", "http://user:pass@localhost"):
            with self.assertRaises(PipelineError):
                local_url(value)


def tokens(access):
    return {"accessToken": access, "refreshToken": "refresh-" + access}
