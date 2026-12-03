"""Validate the exact merged audio format without mutating any input."""

import hashlib
import json
import re
import stat
import subprocess
import tempfile
from pathlib import Path

from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.media.audio.models import AudioRequest
from laoban_pipeline.normalizer import normalize_text
from laoban_pipeline.payloads import SOURCE_ID, load_prepared
from laoban_pipeline.reader import read_json

MAX_ITEMS = 10_000
MAX_AUDIO_BYTES = 2 * 1024 * 1024
SHA256 = re.compile(r"[a-f0-9]{64}")
NATIVE_PROVIDERS = {
    "AUDIO_CMN",
    "WIKIMEDIA_COMMONS",
    "LINGUA_LIBRE",
    "KAIKKI_COMMONS",
    "COMMONS_EXACT_TITLE",
    "SHTOOKA",
    "SINODEX",
}


def checksum(raw: bytes) -> str:
    return hashlib.sha256(raw).hexdigest()


def ordinary_path(path: Path, *, directory: bool = False) -> Path:
    """Reject symlinks/reparse points before following any path component."""
    absolute = path.absolute()
    if ".." in absolute.parts:
        raise PipelineError("Parent traversal is not permitted")
    current = Path(absolute.anchor)
    for part in absolute.parts[1:]:
        current /= part
        info = current.lstat()
        if stat.S_ISLNK(info.st_mode) or (
            getattr(info, "st_file_attributes", 0)
            & getattr(stat, "FILE_ATTRIBUTE_REPARSE_POINT", 0x400)
        ):
            raise PipelineError("Redirected input or report path")
        expected = stat.S_ISDIR if current != absolute or directory else stat.S_ISREG
        if not expected(info.st_mode):
            raise PipelineError("Unexpected file type")
    if absolute.resolve(strict=True) != absolute:
        raise PipelineError("Input path resolves to a different location")
    return absolute


def read_clip(root: Path, relative: str, digest: str) -> bytes:
    if not isinstance(digest, str) or not SHA256.fullmatch(digest):
        raise PipelineError("Invalid audio SHA-256")
    if relative != f"clips/{digest}.mp3":
        raise PipelineError("Clip path must match its SHA-256")
    path = ordinary_path(root / relative)
    with path.open("rb") as stream:
        raw = stream.read(MAX_AUDIO_BYTES + 1)
    if not 0 < len(raw) <= MAX_AUDIO_BYTES:
        raise PipelineError("MP3 size must be within 1–2097152 bytes")
    if checksum(raw) != digest:
        raise PipelineError("Audio checksum mismatch")
    return raw


def decode_mp3(raw: bytes) -> None:
    """Decode a private copy of the hashed bytes; no network or re-encoding."""
    with tempfile.TemporaryDirectory(prefix="laoban-hybrid-") as folder:
        path = Path(folder) / "clip.mp3"
        path.write_bytes(raw)
        common = ["-v", "error", "-protocol_whitelist", "file,pipe", "-f", "mp3"]
        try:
            probe = subprocess.run(
                [
                    "ffprobe",
                    *common,
                    "-select_streams",
                    "a:0",
                    "-show_entries",
                    "stream=codec_name:format=duration",
                    "-of",
                    "json",
                    str(path),
                ],
                capture_output=True,
                timeout=30,
                check=True,
            )
            info = json.loads(probe.stdout)
            if (
                len(info["streams"]) != 1
                or info["streams"][0]["codec_name"] != "mp3"
                or not 0.05 <= float(info["format"]["duration"]) <= 30
            ):
                raise ValueError
            subprocess.run(
                [
                    "ffmpeg",
                    *common,
                    "-xerror",
                    "-nostdin",
                    "-i",
                    str(path),
                    "-map",
                    "0:a:0",
                    "-f",
                    "null",
                    "-",
                ],
                capture_output=True,
                timeout=60,
                check=True,
            )
        except FileNotFoundError:
            raise PipelineError(
                "FFmpeg and ffprobe must be available on PATH"
            ) from None
        except (subprocess.SubprocessError, ValueError, KeyError, TypeError):
            raise PipelineError("MP3 decode or duration validation failed") from None


def validate_evidence(value) -> None:
    """Reject invalid Unicode/non-finite metadata before writing a report."""
    pending = [(value, 0)]
    while pending:
        node, depth = pending.pop()
        if depth > 64:
            raise PipelineError("Provenance nesting exceeds 64 levels")
        if isinstance(node, dict):
            pending.extend((key, depth + 1) for key in node)
            pending.extend((child, depth + 1) for child in node.values())
        elif isinstance(node, list):
            pending.extend((child, depth + 1) for child in node)
        elif isinstance(node, str) and (
            chr(0) in node or any(0xD800 <= ord(c) <= 0xDFFF for c in node)
        ):
            raise PipelineError("Invalid Unicode in provenance")
    try:
        json.dumps(value, ensure_ascii=False, allow_nan=False).encode("utf-8")
    except (ValueError, UnicodeError, TypeError):
        raise PipelineError("Invalid provenance JSON") from None


def classify(row: dict) -> tuple[str, dict, dict]:
    selected = row.get("selected")
    metadata = row.get("sourceMetadata", {})
    if not isinstance(selected, dict) or not isinstance(metadata, dict):
        raise PipelineError("Missing or invalid provenance")
    provider = selected.get("provider")
    explicit = row.get("audioSourceType")
    if not isinstance(provider, str):
        raise PipelineError("Invalid audio provider")
    if provider in NATIVE_PROVIDERS and explicit in (None, "NATIVE"):
        kind = "NATIVE"
        # V1 stores provenance in selected; later providers also have metadata.
        fields = ("blob", "filename", "title", "relativePath", "url")
        if not any(
            isinstance(selected.get(key), str) and selected[key].strip()
            for key in fields
        ):
            raise PipelineError("Missing native recording identity")
    elif provider == "KOKORO_TTS" and explicit == "TTS":
        kind = "TTS"
        config = metadata.get("provider")
        if (
            not isinstance(config, dict)
            or not isinstance(config.get("voiceId"), str)
            or not config["voiceId"].strip()
            or type(config.get("speed")) not in (int, float)
            or not 0 < config["speed"] <= 4
            or selected.get("speaker") != config["voiceId"]
            or selected.get("speed") != config["speed"]
        ):
            raise PipelineError("Missing or inconsistent TTS configuration")
    else:
        raise PipelineError("Unknown or inconsistent audio source type")
    validate_evidence(selected)
    validate_evidence(metadata)
    # Keep evidence; no inferred rights or pronunciation approval.
    return kind, selected, metadata


def inspect_manifest(
    prepared: Path, manifest: Path, id_mode: str, *, decoder=decode_mp3, progress=None
) -> dict:
    prepared = ordinary_path(prepared)
    manifest = ordinary_path(manifest)
    prepared_raw, _ = read_json(prepared)
    source_hash, records, warnings = load_prepared(prepared)
    if checksum(read_json(prepared)[0]) != checksum(prepared_raw):
        raise PipelineError("Prepared dataset changed while reading")
    if id_mode not in {"raw", "hashed"}:
        raise PipelineError("Explicit raw or hashed request ID mode required")
    if not 1 <= len(records) <= MAX_ITEMS:
        raise PipelineError("Expected 1–10000 prepared vocabulary items")
    by_request = {}
    for record in records:
        if not SOURCE_ID.fullmatch(record.source_id):
            raise PipelineError("Unsupported vocabulary source ID")
        request_id = (
            record.source_id
            if id_mode == "raw"
            else checksum(record.source_id.encode("utf-8"))
        )
        if request_id in by_request:
            raise PipelineError("Ambiguous request ID")
        by_request[request_id] = record
    manifest_raw, data = read_json(manifest)
    if (
        not isinstance(data, dict)
        or data.get("schemaVersion") != "native-audio-merged-1"
        or data.get("publicationApproved") is not False
        or not isinstance(data.get("items"), list)
        or not 1 <= len(data["items"]) <= MAX_ITEMS
    ):
        raise PipelineError("Expected unpublished native-audio-merged-1 manifest")
    errors = []
    items = []
    seen = set()
    decoded = set()
    for index, row in enumerate(data["items"], 1):
        try:
            if not isinstance(row, dict) or not isinstance(row.get("request"), dict):
                raise PipelineError("Invalid manifest item")
            request = AudioRequest(**row["request"])
            if request.id in seen:
                raise PipelineError("Duplicate request ID")
            seen.add(request.id)
            record = by_request.get(request.id)
            if record is None:
                raise PipelineError("Request ID is absent from prepared vocabulary")
            if (
                request.category != "vocabulary"
                or normalize_text(request.hanzi) != record.hanzi
                or normalize_text(request.pinyin) != record.pinyin
            ):
                raise PipelineError("Vocabulary Hanzi or Pinyin mismatch")
            if row.get("downloadStatus") != "DOWNLOADED":
                raise PipelineError("Audio is missing or failed")
            kind, selected, metadata = classify(row)
            evidence = {
                key: row[key]
                for key in (
                    "qualityStatus",
                    "pipelineVersion",
                    "generationStatus",
                    "metrics",
                    "phonemes",
                    "pronunciationMode",
                )
                if key in row
            }
            validate_evidence(evidence)
            digest = row.get("sha256")
            raw = read_clip(manifest.parent, row.get("file"), digest)
            if digest not in decoded:
                decoder(raw)
                decoded.add(digest)
            items.append(
                {
                    "sourceId": record.source_id,
                    "sourceRow": record.source_row,
                    "requestId": request.id,
                    "hanzi": record.hanzi,
                    "pinyin": record.pinyin,
                    "file": row["file"],
                    "sha256": digest,
                    "sizeBytes": len(raw),
                    "sourceType": kind,
                    "selected": selected,
                    "sourceMetadata": metadata,
                    "manifestEvidence": evidence,
                    "reviewStatus": "PENDING_REVIEW",
                    "rightsStatus": "PENDING",
                }
            )
        except PipelineError as exc:
            errors.append({"manifestRow": index, "reason": str(exc)})
        except (OSError, TypeError, ValueError, KeyError):
            errors.append(
                {"manifestRow": index, "reason": "Invalid item or local file"}
            )
        if progress is not None:
            progress(index, len(data["items"]), len(errors))
    for request_id in sorted(by_request.keys() - seen):
        errors.append(
            {
                "sourceId": by_request[request_id].source_id,
                "reason": "Vocabulary has no manifest request",
            }
        )
    if checksum(read_json(manifest)[0]) != checksum(manifest_raw):
        raise PipelineError("Manifest changed while reading")
    if checksum(read_json(prepared)[0]) != checksum(prepared_raw):
        raise PipelineError("Prepared dataset changed during validation")
    return {
        "schemaVersion": "hybrid-validation-1",
        "manifestChecksum": checksum(manifest_raw),
        "sourceChecksum": source_hash,
        "preparedChecksum": checksum(prepared_raw),
        "idMode": id_mode,
        "totalVocabulary": len(records),
        "manifestItems": len(data["items"]),
        "validAudio": len(items),
        "native": sum(item["sourceType"] == "NATIVE" for item in items),
        "tts": sum(item["sourceType"] == "TTS" for item in items),
        "uniqueClips": len(decoded),
        "vocabularyWarnings": warnings,
        "valid": not errors and len(items) == len(records),
        "items": items,
        "errors": errors,
    }
