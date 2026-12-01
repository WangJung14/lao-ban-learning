"""Interpret server job state and reconcile uncertain transitions."""

import time
from collections.abc import Callable

from .client import ApiError, BackendClient, UncertainRequest, uuid_text
from .dataset import PipelineError

KNOWN = {
    "RECEIVED",
    "VALIDATION_FAILED",
    "VALIDATED",
    "QUEUED",
    "PROCESSING",
    "COMPLETED",
    "FAILED",
    "CANCELLED",
}


def check_job(job: dict, draft_id: str, count: int, job_id: str | None = None) -> str:
    actual_id = uuid_text(job.get("id"))
    status = job.get("status")
    if (
        job_id is not None
        and actual_id != job_id
        or job.get("draftId") != draft_id
        or type(job.get("totalItems")) is not int
        or job["totalItems"] != count
        or not isinstance(status, str)
        or status not in KNOWN
    ):
        raise PipelineError("Unexpected import job identity or status")
    committed = job.get("committedItems")
    if type(committed) is not int or committed != (
        count if status == "COMPLETED" else 0
    ):
        raise PipelineError("Backend returned inconsistent committed item count")
    return status


def transition(client: BackendClient, job_id: str, action: str) -> dict:
    try:
        return client.action(job_id, action)
    except UncertainRequest:
        return client.job(job_id)
    except ApiError as exc:
        if exc.status == 409 or exc.status >= 500:
            return client.job(job_id)
        raise


def poll(
    client: BackendClient,
    job_id: str,
    observe: Callable[[dict], str],
    *,
    timeout: float = 180,
    interval: float = 2,
) -> dict:
    deadline = time.monotonic() + timeout
    while True:
        job = client.job(job_id)
        status = observe(job)
        if status not in {"QUEUED", "PROCESSING"}:
            return job
        remaining = deadline - time.monotonic()
        if remaining <= 0:
            raise PipelineError("Polling timed out; use resume, not a new import")
        time.sleep(min(interval, remaining))
