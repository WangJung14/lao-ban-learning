"""Bounded HTTP client for existing local/test ADMIN APIs."""

import ipaddress
import time
from urllib.parse import urlsplit
from uuid import UUID

import httpx

from .dataset import PipelineError


class ApiError(PipelineError):
    def __init__(self, status: int, method: str = "", path: str = ""):
        self.status = status
        # Never include query parameters, headers, request/response bodies or origins.
        route = urlsplit(path).path
        context = f" ({method} {route})" if method and route else ""
        super().__init__(f"Backend returned HTTP {status}{context}")


class UncertainRequest(PipelineError):
    """The request may have reached the server; reconcile before writing again."""


def local_url(value: str) -> str:
    try:
        parsed = urlsplit(value)
        host = parsed.hostname or ""
        loopback = host == "localhost"
        if not loopback:
            loopback = ipaddress.ip_address(host).is_loopback
        if (
            parsed.scheme not in {"http", "https"}
            or not loopback
            or parsed.username
            or parsed.password
            or parsed.path not in {"", "/"}
            or parsed.query
            or parsed.fragment
        ):
            raise ValueError
        _ = parsed.port
    except ValueError:
        raise PipelineError("Backend URL must be a loopback HTTP(S) origin") from None
    return value.rstrip("/")


def uuid_text(value: object) -> str:
    try:
        if not isinstance(value, str):
            raise ValueError
        return str(UUID(value))
    except ValueError:
        raise PipelineError("Invalid UUID in request or backend response") from None


class BackendClient:
    def __init__(
        self,
        base_url: str,
        transport: httpx.BaseTransport | None = None,
    ):
        self.base_url = local_url(base_url)
        self.http_request_count = 0
        self.http = httpx.Client(
            base_url=self.base_url,
            timeout=httpx.Timeout(30, connect=5),
            follow_redirects=False,
            trust_env=False,
            transport=transport,
            event_hooks={"request": [self._count_request]},
        )
        self._access_token = None
        self._refresh_token = None
        self.actor_id = None

    def _count_request(self, request):
        self.http_request_count += 1

    def __enter__(self):
        return self

    def __exit__(self, *args):
        self.close()

    def close(self) -> None:
        self._access_token = None
        self._refresh_token = None
        self.http.close()

    def _send(self, method: str, path: str, *, authenticated: bool, **kwargs):
        headers = dict(kwargs.pop("headers", {}))
        if authenticated:
            if not self._access_token:
                raise PipelineError("Authenticate before accessing ADMIN APIs")
            headers["Authorization"] = f"Bearer {self._access_token}"
        try:
            return self.http.request(method, path, headers=headers, **kwargs)
        except httpx.RequestError:
            raise UncertainRequest(
                "Network request failed; inspect or resume"
            ) from None

    @staticmethod
    def _object(response: httpx.Response) -> dict:
        try:
            data = response.json()
        except ValueError:
            raise PipelineError("Backend returned invalid JSON") from None
        if not isinstance(data, dict):
            raise PipelineError("Backend returned an unexpected response")
        return data

    def _accept_tokens(self, response: httpx.Response, path: str) -> None:
        if response.status_code != 200:
            raise ApiError(response.status_code, "POST", path)
        data = self._object(response)
        access = data.get("accessToken")
        refresh = data.get("refreshToken")
        if not isinstance(access, str) or not access:
            raise PipelineError("Backend did not return an access token")
        if not isinstance(refresh, str) or not refresh:
            raise PipelineError("Backend did not return a refresh token")
        self._access_token = access
        self._refresh_token = refresh

    def login(self, email: str, password: str) -> None:
        response = self._send(
            "POST",
            "/api/v1/auth/login",
            authenticated=False,
            json={"email": email, "password": password},
        )
        self._accept_tokens(response, "/api/v1/auth/login")
        me = self.request("GET", "/api/v1/me", expected=200)
        if me.get("role") != "ADMIN":
            raise PipelineError("The authenticated account is not ADMIN")
        self.actor_id = uuid_text(me.get("id"))

    def _refresh(self) -> None:
        token = self._refresh_token
        self._access_token = None
        self._refresh_token = None
        if not token:
            raise PipelineError("Session expired; login again using resume")
        # A rotated token must never be retried after an uncertain response.
        response = self._send(
            "POST",
            "/api/v1/auth/refresh",
            authenticated=False,
            json={"refreshToken": token},
        )
        self._accept_tokens(response, "/api/v1/auth/refresh")

    def request(
        self,
        method: str,
        path: str,
        *,
        expected: int | tuple[int, ...],
        expect_array: bool = False,
        **kwargs,
    ) -> dict | list[dict]:
        for attempt in range(3):
            try:
                response = self._send(method, path, authenticated=True, **kwargs)
            except UncertainRequest:
                if method != "GET" or attempt == 2:
                    raise
                time.sleep(0.25 * (attempt + 1))
                continue
            if response.status_code == 401 and attempt == 0:
                self._refresh()
                continue
            if method == "GET" and response.status_code >= 500 and attempt < 2:
                time.sleep(0.25 * (attempt + 1))
                continue
            accepted = (expected,) if isinstance(expected, int) else expected
            if response.status_code not in accepted:
                raise ApiError(response.status_code, method, path)
            if expect_array:
                try:
                    rows = response.json()
                except ValueError:
                    raise PipelineError("Backend returned invalid JSON") from None
                if (
                    not isinstance(rows, list)
                    or len(rows) > 1000
                    or any(not isinstance(row, dict) for row in rows)
                ):
                    raise PipelineError("Invalid source mapping response")
                return rows
            return self._object(response)
        raise PipelineError("Request retry limit exceeded")

    def verify_target(self, level_id: str, draft_id: str) -> dict:
        level_id = uuid_text(level_id)
        draft_id = uuid_text(draft_id)
        level = self.request("GET", f"/api/v1/admin/levels/{level_id}", expected=200)
        if (
            level.get("id") != level_id
            or level.get("draftId") != draft_id
            or level.get("archived") is not False
        ):
            raise PipelineError("Target is not the active managed draft of the level")
        return level

    def pages(self, path: str, params: dict):
        for page in range(10_001):
            response = self.request(
                "GET",
                path,
                expected=200,
                params={**params, "page": page, "size": 100},
            )
            items = response.get("items")
            pages = response.get("totalPages")
            if not isinstance(items, list) or type(pages) is not int or pages < 0:
                raise PipelineError("Invalid paginated backend response")
            if any(not isinstance(item, dict) for item in items):
                raise PipelineError("Invalid paginated item")
            yield from items
            if page + 1 >= pages:
                return
        raise PipelineError("Backend pagination exceeded limit")

    def topic_ids(self, level_id: str, draft_id: str) -> dict[str, str]:
        topics = {}
        for topic in self.pages(
            "/api/v1/admin/topics", {"levelId": level_id, "draftId": draft_id}
        ):
            if topic.get("archived") is not False:
                continue
            if topic.get("levelId") != level_id or topic.get("draftId") != draft_id:
                raise PipelineError("Topic belongs to another draft")
            code = topic.get("code")
            if code is None:
                continue
            if not isinstance(code, str) or code in topics:
                raise PipelineError("Invalid or duplicate backend topic code")
            topics[code] = uuid_text(topic.get("id"))
        return topics

    def submit(self, payload: bytes, key: str) -> dict:
        return self.request(
            "POST",
            "/api/v1/admin/imports",
            expected=202,
            content=payload,
            headers={
                "Content-Type": "application/json",
                "Idempotency-Key": uuid_text(key),
            },
        )

    def job(self, job_id: str) -> dict:
        return self.request("GET", self.job_path(job_id), expected=200)

    @staticmethod
    def job_path(job_id: str) -> str:
        return f"/api/v1/admin/imports/{uuid_text(job_id)}"

    def action(self, job_id: str, action: str) -> dict:
        statuses = {"validate": 200, "apply": 202, "retry": 202}
        if action not in statuses:
            raise PipelineError("Unsupported import action")
        return self.request(
            "POST",
            self.job_path(job_id) + "/" + action,
            expected=statuses[action],
        )

    def source_mappings(self, job_id: str) -> list[dict]:
        return self.request(
            "GET", self.job_path(job_id) + "/mappings", expected=200, expect_array=True
        )

    def diagnostics(self, job_id: str) -> list[dict]:
        return list(self.pages(self.job_path(job_id) + "/errors", {}))
