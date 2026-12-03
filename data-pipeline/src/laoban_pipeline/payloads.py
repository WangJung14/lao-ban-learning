"""Build deterministic, bounded requests and keep source row mappings locally."""

import hashlib
import json
import re
import unicodedata
from dataclasses import dataclass
from pathlib import Path
from uuid import UUID

from .classification import TOPIC_CODE
from .dataset import Diagnostic, PipelineError, Vocabulary
from .deduplication import find_duplicates
from .quality import DEFAULT_SCHEMA, require_valid_payload, validate_record
from .reader import read_json, valid_source_id

SOURCE_ID = re.compile(r"[A-Za-z0-9][A-Za-z0-9._:-]{0,127}")

MAX_ITEMS = 1000
MAX_BYTES = 5 * 1024 * 1024


@dataclass(frozen=True)
class Batch:
    payload: bytes
    source_rows: tuple[tuple[str, int], ...]

    @property
    def checksum(self) -> str:
        return hashlib.sha256(self.payload).hexdigest()


def load_prepared(path: Path) -> tuple[str, tuple[Vocabulary, ...], bool]:
    _, data = read_json(path)
    return parse_prepared(data)


def parse_prepared(data: object) -> tuple[str, tuple[Vocabulary, ...], bool]:
    """Validate the exact parsed snapshot supplied by the caller."""
    try:
        if data["schemaVersion"] != "prepared-1":
            raise ValueError
        checksum = data["sourceChecksum"]
        if len(checksum) != 64 or any(c not in "0123456789abcdef" for c in checksum):
            raise ValueError
        if any(
            not isinstance(record["topic_codes"], list) for record in data["records"]
        ):
            raise ValueError
        records = tuple(
            Vocabulary(**{**record, "topic_codes": tuple(record["topic_codes"])})
            for record in data["records"]
        )
        issues = [Diagnostic(**issue) for issue in data["diagnostics"]]
        if any(issue.severity not in {"ERROR", "WARNING"} for issue in issues):
            raise ValueError
        if not records or len({r.source_id for r in records}) != len(records):
            raise ValueError
        if any(
            not isinstance(r.source_id, str)
            or not valid_source_id(r.source_id)
            or type(r.source_row) is not int
            or r.source_row < 1
            or len(r.topic_codes) > 50
            or any(
                not isinstance(code, str) or not TOPIC_CODE.fullmatch(code)
                for code in r.topic_codes
            )
            or len(set(r.topic_codes)) != len(r.topic_codes)
            for r in records
        ):
            raise ValueError
        errors = find_duplicates(records)
        for record in records:
            errors.extend(validate_record(record))
    except (KeyError, TypeError, ValueError, AttributeError):
        raise PipelineError("Invalid prepared dataset; run prepare again") from None
    if errors or any(issue.severity == "ERROR" for issue in issues):
        raise PipelineError("Prepared dataset contains unresolved errors")
    return checksum, records, any(issue.severity == "WARNING" for issue in issues)


def serialize(value: object) -> bytes:
    return json.dumps(
        value,
        ensure_ascii=False,
        sort_keys=True,
        separators=(",", ":"),
        allow_nan=False,
    ).encode("utf-8")


def build_item(record: Vocabulary, topics: dict[str, str]) -> dict:
    if not isinstance(record.source_id, str) or not SOURCE_ID.fullmatch(
        record.source_id
    ):
        raise PipelineError("Source ID must be 1–128 supported ASCII characters")
    item = {
        "sourceId": record.source_id,
        "hanzi": record.hanzi,
        "pinyin": record.pinyin,
        "meaning_vi": record.meaning_vi,
        "meaning_en": record.meaning_en,
    }
    if record.topic_codes:
        try:
            item["topicIds"] = [topics[code] for code in record.topic_codes]
        except KeyError:
            raise PipelineError("A topic code is missing in the target draft") from None
    return item


def build_batches(
    records: tuple[Vocabulary, ...],
    draft_id: str,
    source_name: str,
    license_reference: str,
    topics: dict[str, str],
    *,
    limit: int = MAX_ITEMS,
    schema_path: Path = DEFAULT_SCHEMA,
) -> list[Batch]:
    if not records or not 1 <= limit <= MAX_ITEMS:
        raise PipelineError("Invalid dataset or batch limit")
    source_name = unicodedata.normalize("NFC", source_name.strip())
    license_reference = license_reference.strip()
    if not source_name or not license_reference:
        raise PipelineError("Source and license reference are required")
    try:
        draft_id = str(UUID(draft_id))
    except ValueError:
        raise PipelineError("Invalid draft UUID") from None
    envelope = {
        "schemaVersion": "1.0",
        "draftId": draft_id,
        "mode": "CREATE_ONLY",
        "source": {"name": source_name, "licenseReference": license_reference},
        "items": [],
    }
    empty_size = len(serialize(envelope))
    batches = []
    items = []
    rows = []
    size = empty_size

    def flush() -> None:
        payload = {**envelope, "items": items}
        require_valid_payload(payload, schema_path)
        batches.append(Batch(serialize(payload), tuple(rows)))

    for record in records:
        item = build_item(record, topics)
        item_size = len(serialize(item))
        if empty_size + item_size > MAX_BYTES:
            raise PipelineError("Single vocabulary item exceeds request byte limit")
        if items and (len(items) >= limit or size + item_size + 1 > MAX_BYTES):
            flush()
            items = []
            rows = []
            size = empty_size
        size += item_size + bool(items)
        items.append(item)
        rows.append((record.source_id, record.source_row))
    if items:
        flush()
    return batches
