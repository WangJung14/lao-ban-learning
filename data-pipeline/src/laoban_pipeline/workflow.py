"""Drive sequential import batches without skipping review or replaying writes."""

from collections.abc import Callable
from pathlib import Path

from .checkpoint import Checkpoint, Run, SavedBatch
from .client import BackendClient, uuid_text
from .dataset import PipelineError
from .jobs import check_job, poll, transition
from .reports import write_json

Approval = Callable[[dict, list[dict], bool], bool]


def save_diagnostics(folder: Path, batch: SavedBatch, diagnostics: list[dict]) -> None:
    mapped = []
    for issue in diagnostics:
        row = issue.get("row")
        if type(row) is not int or not 1 <= row <= len(batch.source_rows):
            raise PipelineError("Backend returned an invalid diagnostic row")
        source_id, source_row = batch.source_rows[row - 1]
        mapped.append({**issue, "sourceId": source_id, "sourceRow": source_row})
    write_json(folder / f"batch-{batch.number}-diagnostics.json", mapped)


def verify_run(client: BackendClient, run: Run) -> None:
    if client.base_url != run.base_url or client.actor_id != run.actor_id:
        raise PipelineError("Resume requires the original backend and ADMIN account")
    client.verify_target(run.level_id, run.draft_id)


def execute_run(
    client: BackendClient,
    store: Checkpoint,
    run: Run,
    approve: Approval,
    report_folder: Path,
    *,
    retry_failed: bool = False,
    timeout: float = 180,
) -> int:
    verify_run(client, run)
    committed = 0
    for batch in store.batches(run.id):
        if batch.status == "COMPLETED":
            committed += len(batch.source_rows)
            continue
        committed += execute_batch(
            client,
            store,
            run,
            batch,
            approve,
            report_folder,
            retry_failed=retry_failed,
            timeout=timeout,
        )
    return committed


def execute_batch(
    client: BackendClient,
    store: Checkpoint,
    run: Run,
    batch: SavedBatch,
    approve: Approval,
    report_folder: Path,
    *,
    retry_failed: bool,
    timeout: float,
) -> int:
    count = len(batch.source_rows)
    if batch.job_id is None:
        job = client.submit(batch.payload, batch.key)
    else:
        job = client.job(batch.job_id)
    job_id = uuid_text(job.get("id"))

    def observe(value: dict) -> str:
        status = check_job(value, run.draft_id, count, job_id)
        if value.get("actorId") != run.actor_id:
            raise PipelineError("Import job belongs to another operator")
        store.observe(batch, job_id, status)
        print(f"Batch {batch.number}: {status} ({value['committedItems']}/{count})")
        return status

    status = observe(job)
    if status == "RECEIVED":
        job = transition(client, job_id, "validate")
        status = observe(job)

    if status in {"VALIDATED", "VALIDATION_FAILED", "FAILED"}:
        diagnostics = client.diagnostics(job_id)
        save_diagnostics(report_folder, batch, diagnostics)
        if status == "VALIDATION_FAILED":
            raise PipelineError("Validation failed; inspect diagnostics")
        if status == "FAILED":
            if not retry_failed or type(job.get("attempt")) is not int:
                raise PipelineError("Job failed; inspect diagnostics before retry")
            if job["attempt"] >= 3:
                raise PipelineError("Backend retry limit reached")
        if job.get("invalidItems") != 0 or job.get("validItems") != count:
            raise PipelineError("Job does not have a successful validation")
        if not approve(job, diagnostics, bool(run.local_warnings)):
            raise PipelineError("Apply not approved; resume the saved run")
        # A previous run may already have applied; server state is authoritative.
        action = "retry" if status == "FAILED" else "apply"
        job = transition(client, job_id, action)
        status = observe(job)

    if status in {"QUEUED", "PROCESSING"}:
        job = poll(client, job_id, observe, timeout=timeout)
        status = job["status"]
    if status != "COMPLETED":
        raise PipelineError(f"Job stopped at {status}; inspect or resume")
    return count
