"""Media API adapter; writes are never automatically replayed on uncertainty."""

import hashlib

import httpx

from laoban_pipeline.client import ApiError, BackendClient, UncertainRequest, uuid_text
from laoban_pipeline.dataset import PipelineError

from .manifest import MAX_AUDIO_BYTES

PREFIX = "/api/v1/admin"


class MediaClient(BackendClient):
    max_media_bytes = MAX_AUDIO_BYTES
    media_type = "AUDIO"
    preview_type = "audio/mpeg"

    def initialize(self, declaration: dict, key: str) -> dict:
        return self.request(
            "POST",
            PREFIX + "/media/uploads",
            expected=(200, 201),
            json=declaration,
            headers={"Idempotency-Key": uuid_text(key)},
        )

    @staticmethod
    def upload_path(upload_id: str) -> str:
        return PREFIX + "/media/uploads/" + uuid_text(upload_id)

    @staticmethod
    def asset_path(asset_id: str) -> str:
        return PREFIX + "/media/" + uuid_text(asset_id)

    def upload(self, upload_id: str) -> dict:
        return self.request("GET", self.upload_path(upload_id), expected=200)

    def stage(self, upload_id: str, raw: bytes) -> dict:
        if not 0 < len(raw) <= self.max_media_bytes:
            raise PipelineError("Media exceeds upload bounds")
        return self.request(
            "PUT",
            self.upload_path(upload_id) + "/content",
            expected=200,
            content=raw,
            headers={"Content-Type": "application/octet-stream"},
        )

    def complete(self, upload_id: str) -> dict:
        return self.request(
            "POST", self.upload_path(upload_id) + "/complete", expected=200
        )

    def asset(self, asset_id: str) -> dict:
        return self.request("GET", self.asset_path(asset_id), expected=200)

    def assets_by_digest(self, digest: str):
        return self.pages(
            PREFIX + "/media", {"mediaType": self.media_type, "sha256": digest}
        )

    def preview_hash(self, asset_id: str, size: int) -> str:
        """Stream bounded bytes, without storing a second media copy."""
        return self._preview_hash(
            asset_id, size, self.max_media_bytes, self.preview_type
        )

    def preview_audio_hash(self, asset_id: str, size: int) -> str:
        return self._preview_hash(asset_id, size, MAX_AUDIO_BYTES, "audio/mpeg")

    def _preview_hash(self, asset_id, size, max_bytes, media_type):
        if type(size) is not int or not 0 < size <= max_bytes:
            raise PipelineError("Invalid preview size")
        for attempt in range(2):
            if not self._access_token:
                raise PipelineError("Authenticate before preview")
            try:
                with self.http.stream(
                    "GET",
                    self.asset_path(asset_id) + "/preview",
                    headers={
                        "Authorization": f"Bearer {self._access_token}",
                        "Accept": media_type,
                        "Accept-Encoding": "identity",
                    },
                ) as response:
                    status = response.status_code
                    if status == 401 and attempt == 0:
                        pass
                    elif status != 200:
                        raise ApiError(
                            status, "GET", self.asset_path(asset_id) + "/preview"
                        )
                    else:
                        if (
                            response.headers.get("content-type", "").split(";")[0]
                            != media_type
                        ):
                            raise PipelineError("Unexpected preview media type")
                        if (
                            response.headers.get("content-encoding", "identity")
                            != "identity"
                        ):
                            raise PipelineError("Unexpected preview content encoding")
                        total = 0
                        digest = hashlib.sha256()
                        for chunk in response.iter_bytes(chunk_size=65536):
                            total += len(chunk)
                            if total > size:
                                raise PipelineError("Preview exceeds declared size")
                            digest.update(chunk)
                        if total != size:
                            raise PipelineError("Preview size mismatch")
                        return digest.hexdigest()
            except httpx.RequestError:
                raise UncertainRequest("Preview request interrupted") from None
            self._refresh()
        raise PipelineError("Preview authentication failed")

    def decide(self, asset_id: str, slot: str, decision: dict) -> dict:
        if slot not in {"review", "rights"}:
            raise PipelineError("Unsupported decision type")
        return self.request(
            "POST", self.asset_path(asset_id) + "/" + slot, expected=200, json=decision
        )

    def word(self, word_id: str, draft_id: str) -> dict:
        return self.request(
            "GET",
            PREFIX + "/words/" + uuid_text(word_id),
            expected=200,
            params={"draftId": uuid_text(draft_id)},
        )

    def word_media(self, word_id: str, draft_id: str) -> dict:
        return self.request(
            "GET",
            PREFIX + "/words/" + uuid_text(word_id) + "/media",
            expected=200,
            params={"draftId": uuid_text(draft_id)},
        )

    def replace_audio(self, word_id: str, draft_id: str, revision: int, items: list):
        return self.request(
            "PUT",
            PREFIX + "/words/" + uuid_text(word_id) + "/audio",
            expected=200,
            json={
                "draftId": uuid_text(draft_id),
                "expectedRevisionNo": revision,
                "items": items,
            },
        )

    def coverage(self, level_id: str, draft_id: str) -> dict:
        return self.request(
            "GET",
            PREFIX + "/levels/" + uuid_text(level_id) + "/media-coverage",
            expected=200,
            params={"draftId": uuid_text(draft_id)},
        )
