"""Export authoritative mappings from completed import jobs, never guess IDs."""

import json
from pathlib import Path

from .checkpoint import Checkpoint, Run
from .client import BackendClient, uuid_text
from .dataset import PipelineError
from .jobs import check_job
from .reports import write_json


def export_mappings(
    client: BackendClient, store: Checkpoint, run: Run, output: Path
) -> int:
    if client.base_url != run.base_url or client.actor_id != run.actor_id:
        raise PipelineError("Mapping export requires the original backend and ADMIN")
    rows = []
    source_keys = set()
    word_ids = set()
    for batch in store.batches(run.id):
        if batch.status != "COMPLETED" or not batch.job_id:
            raise PipelineError("Complete or resume the import before mapping export")
        payload = json.loads(batch.payload)
        source = payload["source"]["name"]
        items = payload["items"]
        if len(items) != len(batch.source_rows):
            raise PipelineError("Checkpoint row count differs from payload")
        job_id = uuid_text(batch.job_id)
        job = client.job(job_id)
        if (
            check_job(job, run.draft_id, len(items), job_id) != "COMPLETED"
            or job.get("actorId") != run.actor_id
            or job.get("sourceName") != source
        ):
            raise PipelineError("Unexpected completed import job identity")
        mappings = client.source_mappings(job_id)
        if len(mappings) != len(items):
            raise PipelineError(
                "Missing source mappings; legacy jobs require explicit reconciliation"
            )
        by_row = {}
        for mapping in mappings:
            position = mapping.get("rowNumber")
            if (
                type(position) is not int
                or not 1 <= position <= len(items)
                or position in by_row
            ):
                raise PipelineError("Invalid or duplicate mapping row number")
            by_row[position] = mapping
        for position, (item, source_row) in enumerate(
            zip(items, batch.source_rows, strict=True), start=1
        ):
            mapping = by_row[position]
            source_id, original_row = source_row
            word_id = uuid_text(mapping.get("wordId"))
            revision = mapping.get("revisionNo")
            if (
                item.get("sourceId") != source_id
                or mapping.get("sourceId") != source_id
                or mapping.get("sourceName") != source
                or mapping.get("importJobId") != job_id
                or mapping.get("hanzi") != item.get("hanzi")
                or mapping.get("pinyin") != item.get("pinyin")
                or type(revision) is not int
                or revision < 1
                or (source, source_id) in source_keys
                or word_id in word_ids
            ):
                raise PipelineError("Source mapping does not match imported vocabulary")
            source_keys.add((source, source_id))
            word_ids.add(word_id)
            rows.append(
                {
                    **mapping,
                    "wordId": word_id,
                    "sourceRow": original_row,
                }
            )
    write_json(
        output,
        {
            "schemaVersion": "source-mapping-1",
            "runId": run.id,
            "draftId": run.draft_id,
            "sourceChecksum": run.source_checksum,
            "preparedChecksum": run.prepared_checksum,
            "count": len(rows),
            "items": rows,
        },
    )
    return len(rows)
