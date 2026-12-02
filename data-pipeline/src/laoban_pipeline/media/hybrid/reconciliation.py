"""Verify exported mappings against authoritative backend and current draft."""

import unicodedata
from pathlib import Path

from laoban_pipeline.client import ApiError, UncertainRequest, uuid_text
from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.reader import read_json

from .manifest import checksum, ordinary_path

IDENTITY_FIELDS = (
    "sourceName",
    "sourceId",
    "wordId",
    "revisionNo",
    "importJobId",
    "rowNumber",
    "hanzi",
    "pinyin",
)


def positive(value):
    return type(value) is int and value > 0


def read_mapping(validation: dict, path: Path, draft: str, source: str):
    if validation.get("valid") is not True:
        raise PipelineError("Resolve offline validation errors before planning")
    if (
        not isinstance(source, str)
        or not source
        or source != unicodedata.normalize("NFC", source.strip())
        or len(source) > 150
        or any(unicodedata.category(c) in {"Cc", "Cs"} for c in source)
    ):
        raise PipelineError("Invalid exact source namespace")
    path = ordinary_path(path)
    raw, data = read_json(path)
    items = validation["items"]
    if (
        not isinstance(data, dict)
        or data.get("schemaVersion") != "source-mapping-1"
        or data.get("draftId") != draft
        or data.get("sourceChecksum") != validation["sourceChecksum"]
        or data.get("preparedChecksum") != validation["preparedChecksum"]
        or type(data.get("count")) is not int
        or data["count"] != len(items)
        or not isinstance(data.get("items"), list)
        or len(data["items"]) != len(items)
    ):
        raise PipelineError("Source mapping export does not match dataset or draft")
    uuid_text(data.get("runId"))
    by_id = {item["sourceId"]: item for item in items}
    mappings = {}
    words = set()
    positions = set()
    for row in data["items"]:
        if not isinstance(row, dict):
            raise PipelineError("Invalid source mapping row")
        ident = row.get("sourceId")
        if not isinstance(ident, str) or ident not in by_id or ident in mappings:
            raise PipelineError("Unexpected or duplicate mapped source ID")
        item = by_id[ident]
        word = uuid_text(row.get("wordId"))
        job = uuid_text(row.get("importJobId"))
        if (
            row.get("sourceName") != source
            or row.get("wordId") != word
            or row.get("importJobId") != job
            or row.get("hanzi") != item["hanzi"]
            or row.get("pinyin") != item["pinyin"]
            or not positive(row.get("revisionNo"))
            or not positive(row.get("rowNumber"))
            or not positive(row.get("sourceRow"))
            or row["sourceRow"] != item["sourceRow"]
            or word in words
            or (job, row["rowNumber"]) in positions
        ):
            raise PipelineError("Invalid, duplicate or inconsistent source mapping")
        mappings[ident] = row
        words.add(word)
        positions.add((job, row["rowNumber"]))
    return checksum(raw), data["runId"], mappings


def reconcile(
    client,
    validation: dict,
    mapping_path: Path,
    source: str,
    level_id: str,
    draft_id: str,
) -> dict:
    level = uuid_text(level_id)
    draft = uuid_text(draft_id)
    mapping_hash, vocabulary_run, mappings = read_mapping(
        validation, mapping_path, draft, source
    )
    actor = uuid_text(client.actor_id)
    client.verify_target(level, draft)
    prefix = "/api/v1/admin"
    planned = []
    errors = []
    jobs = {}
    for item in validation["items"]:
        ident = item["sourceId"]
        mapping = mappings[ident]
        try:
            job_id = mapping["importJobId"]
            if job_id not in jobs:
                job = client.job(job_id)
                if (
                    job.get("id") != job_id
                    or job.get("draftId") != draft
                    or job.get("sourceName") != source
                    or job.get("status") != "COMPLETED"
                    or not positive(job.get("totalItems"))
                    or not positive(job.get("committedItems"))
                    or job["committedItems"] != job["totalItems"]
                ):
                    raise PipelineError("Import job is not completed for this draft")
                jobs[job_id] = job["totalItems"]
            if mapping["rowNumber"] > jobs[job_id]:
                raise PipelineError("Mapping row exceeds import job size")
            actual = client.request(
                "GET",
                prefix + "/imports/source-mappings",
                expected=200,
                params={"sourceName": source, "sourceId": ident},
            )
            if (
                not isinstance(actual, dict)
                or not positive(actual.get("revisionNo"))
                or not positive(actual.get("rowNumber"))
                or any(actual.get(key) != mapping[key] for key in IDENTITY_FIELDS)
            ):
                raise PipelineError("Authoritative source mapping changed")
            word = client.request(
                "GET",
                prefix + "/words/" + mapping["wordId"],
                expected=200,
                params={"draftId": draft},
            )
            if (
                not isinstance(word, dict)
                or word.get("id") != mapping["wordId"]
                or word.get("draftId") != draft
                or word.get("hanzi") != item["hanzi"]
                or word.get("pinyin") != item["pinyin"]
                or not positive(word.get("revisionNo"))
                or word["revisionNo"] < mapping["revisionNo"]
            ):
                raise PipelineError("Current word identity or reading conflicts")
            planned.append(
                {
                    **item,
                    "wordId": mapping["wordId"],
                    "importJobId": job_id,
                    "originalRevisionNo": mapping["revisionNo"],
                    "observedRevisionNo": word["revisionNo"],
                }
            )
        except ApiError as exc:
            if exc.status not in {404, 409}:
                raise
            errors.append({"sourceId": ident, "reason": f"Backend HTTP {exc.status}"})
        except PipelineError as exc:
            # Network uncertainty is not an item mismatch: stop the run.
            if isinstance(exc, UncertainRequest):
                raise
            errors.append({"sourceId": ident, "reason": str(exc)})
    client.verify_target(level, draft)
    if checksum(read_json(ordinary_path(mapping_path))[0]) != mapping_hash:
        raise PipelineError("Mapping export changed during reconciliation")
    return {
        "schemaVersion": "hybrid-plan-1",
        "backend": client.base_url,
        "actorId": actor,
        "levelId": level,
        "draftId": draft,
        "sourceName": source,
        "vocabularyRunId": vocabulary_run,
        "mappingChecksum": mapping_hash,
        "manifestChecksum": validation["manifestChecksum"],
        "preparedChecksum": validation["preparedChecksum"],
        "sourceChecksum": validation["sourceChecksum"],
        "idMode": validation["idMode"],
        "totalVocabulary": validation["totalVocabulary"],
        "mapped": len(planned),
        "valid": not errors and len(planned) == validation["totalVocabulary"],
        "items": planned,
        "errors": errors,
        "readOnlySnapshot": True,
    }
