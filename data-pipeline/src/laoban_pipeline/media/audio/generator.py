"""Generate and resume a private audio batch with checksum-bound cache entries."""

import hashlib
import os
import re
import tempfile
import time
from dataclasses import asdict
from pathlib import Path

from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.payloads import serialize
from laoban_pipeline.reports import write_json

from .cache import AudioCache
from .encoding import Mp3Encoder
from .kokoro_provider import sha256_file
from .models import AudioProvider, AudioRequest

SHA256 = re.compile(r"[0-9a-f]{64}")


def cache_key(request: AudioRequest, configuration: dict) -> str:
    return hashlib.sha256(
        serialize({"request": asdict(request), "configuration": configuration})
    ).hexdigest()


def cached_record(cache: AudioCache, key: str, encoder: Mp3Encoder) -> dict | None:
    record = cache.get(key)
    if not isinstance(record, dict):
        return None
    digest = record.get("sha256")
    if not isinstance(digest, str) or not SHA256.fullmatch(digest):
        return None
    path = cache.root / "clips" / (digest + ".mp3")
    if not path.is_file() or sha256_file(path) != digest:
        return None
    if record.get("file") != f"clips/{digest}.mp3":
        return None
    try:
        encoder.validate(path)
    except PipelineError:
        return None
    return {**record, "cacheHit": True, "qualityStatus": "PENDING_REVIEW"}


def generate_one(
    request: AudioRequest,
    provider: AudioProvider,
    encoder: Mp3Encoder,
    cache: AudioCache,
    configuration: dict,
) -> dict:
    key = cache_key(request, configuration)
    previous = cached_record(cache, key, encoder)
    if previous is not None:
        return previous
    start = time.perf_counter()
    clips = cache.root / "clips"
    clips.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(dir=cache.root) as folder:
        wav = Path(folder) / "audio.wav"
        mp3 = Path(folder) / "audio.mp3"
        result = provider.generate(request, wav)
        metrics = encoder.encode(wav, mp3)
        digest = sha256_file(mp3)
        target = clips / (digest + ".mp3")
        os.replace(mp3, target)
    record = {
        "request": asdict(request),
        "cacheKey": key,
        "sha256": digest,
        "file": f"clips/{digest}.mp3",
        "phonemes": result.phonemes,
        "pronunciationMode": result.pronunciation_mode,
        "qualityStatus": "PENDING_REVIEW",
        "generationStatus": "GENERATED",
        "metrics": asdict(metrics),
        "elapsedSeconds": time.perf_counter() - start,
        "cacheHit": False,
    }
    cache.save(key, record)
    return record


def generate_batch(
    requests: list[AudioRequest],
    provider: AudioProvider,
    encoder: Mp3Encoder,
    output: Path,
) -> dict:
    configuration = {
        "provider": provider.fingerprint(),
        "encoding": encoder.fingerprint(),
    }
    records = []
    with AudioCache(output) as cache:
        for request in requests:
            try:
                record = generate_one(request, provider, encoder, cache, configuration)
            except (PipelineError, OSError, RuntimeError, ValueError) as error:
                message = (
                    str(error)
                    if isinstance(error, PipelineError)
                    else "Synthesis failed"
                )
                record = {
                    "request": asdict(request),
                    "generationStatus": "FAILED",
                    "qualityStatus": "PENDING_REVIEW",
                    "error": message,
                }
            records.append(record)
            print(f"{request.id}: {record['generationStatus']}", flush=True)
        manifest = {
            "schemaVersion": "audio-spike-1",
            "configuration": configuration,
            "items": records,
            "generated": sum(r["generationStatus"] == "GENERATED" for r in records),
            "failed": sum(r["generationStatus"] == "FAILED" for r in records),
            "publicationApproved": False,
        }
        write_json(output / "manifest.json", manifest)
    return manifest
