"""Read synthetic benchmark cases or prepared vocabulary without ID guessing."""

import hashlib
from pathlib import Path

from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.payloads import load_prepared
from laoban_pipeline.reader import read_json

from .models import AudioRequest


def read_requests(path: Path) -> list[AudioRequest]:
    _, raw = read_json(path)
    if isinstance(raw, dict) and raw.get("schemaVersion") == "prepared-1":
        _, records, _ = load_prepared(path)
        requests = [
            AudioRequest(
                hashlib.sha256(record.source_id.encode("utf-8")).hexdigest(),
                record.hanzi,
                record.pinyin,
            )
            for record in records
        ]
    elif isinstance(raw, list):
        try:
            requests = [AudioRequest(**row) for row in raw]
        except (TypeError, AttributeError):
            raise PipelineError("Invalid benchmark request format") from None
    else:
        raise PipelineError("Expected benchmark array or prepared-1 dataset")
    if not requests or len(requests) > 10000:
        raise PipelineError("Expected 1–10000 audio requests")
    if len({request.id for request in requests}) != len(requests):
        raise PipelineError("Duplicate audio request IDs")
    return requests
