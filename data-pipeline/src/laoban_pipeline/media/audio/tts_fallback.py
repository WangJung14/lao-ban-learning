"""Local Kokoro fallback for unresolved vocabulary; never replace native clips."""

import argparse
import shutil
import sys
import tempfile
from dataclasses import asdict
from pathlib import Path

from laoban_pipeline.dataset import PipelineError

from . import native_v3 as v3
from . import native_v4 as v4
from .encoding import Mp3Encoder
from .generator import generate_batch
from .kokoro_provider import CANDIDATE_VOICES, KokoroProvider
from .models import AudioRequest
from .native_v2 import digest

SCHEMA = "tts-fallback-1"


def unresolved(base):
    rows = v4.base_items(base)
    return [
        AudioRequest(**row["request"])
        for row in rows
        if row["downloadStatus"] != "DOWNLOADED"
    ]


def supplement(base, output, provider, encoder, *, limit=None):
    v3.protect(output, [base])
    all_requests = unresolved(base)
    if limit is not None and limit < 1:
        raise ValueError("Sample limit must be positive")
    requests = all_requests if limit is None else all_requests[:limit]
    fingerprint = digest(base)
    output.mkdir(parents=True, exist_ok=True)
    engine = output / "engine"
    generated = (
        generate_batch(requests, provider, encoder, engine)
        if requests
        else {"configuration": {}, "items": []}
    )
    if digest(base) != fingerprint:
        raise ValueError("Base manifest changed during generation")
    records = []
    by_id = {r["request"]["id"]: r for r in generated["items"]}
    if len(by_id) != len(requests):
        raise ValueError("Generation result count differs from requested words")
    folder = output / "clips"
    folder.mkdir(exist_ok=True)
    config = generated["configuration"]
    for request in requests:
        req = asdict(request)
        result = by_id[request.id]
        if result["request"] != req:
            raise ValueError("Generated request differs")
        row = {
            "request": req,
            "audioSourceType": "TTS",
            "qualityStatus": "PENDING_REVIEW",
            "downloadStatus": "FAILED",
            "generationStatus": result["generationStatus"],
            "selected": {
                "provider": "KOKORO_TTS",
                "speaker": config["provider"]["voiceId"],
                "matchType": "SYNTHETIC_FALLBACK",
                "speed": config["provider"]["speed"],
            },
            "sourceMetadata": config,
        }
        if result["generationStatus"] == "GENERATED":
            sha = result["sha256"]
            if (
                len(sha) != 64
                or any(ch not in "0123456789abcdef" for ch in sha)
                or result["file"] != f"clips/{sha}.mp3"
            ):
                raise ValueError("Invalid synthesized clip identity")
            src = engine / result["file"]
            if digest(src) != sha:
                raise ValueError("Synthesized clip checksum differs")
            dest = folder / f"{sha}.mp3"
            if not dest.is_file() or digest(dest) != sha:
                with tempfile.TemporaryDirectory(dir=folder) as tmp:
                    pending = Path(tmp) / "clip.mp3"
                    shutil.copyfile(src, pending)
                    if digest(pending) != sha:
                        raise ValueError("Copied clip checksum differs")
                    pending.replace(dest)
            row.update(
                downloadStatus="DOWNLOADED",
                file=f"clips/{sha}.mp3",
                sha256=sha,
                metrics=result["metrics"],
                phonemes=result["phonemes"],
                pronunciationMode=result["pronunciationMode"],
                cacheHit=result.get("cacheHit", False),
            )
        else:
            row["error"] = result.get("error", "Synthesis failed")
        records.append(row)
    manifest = {
        "schemaVersion": SCHEMA,
        "baseSha256": fingerprint,
        "configuration": config,
        "sampleOnly": limit is not None,
        "totalUnresolved": len(all_requests),
        "publicationApproved": False,
        "items": records,
    }
    v3.summarize(output, manifest)
    print(f"TTS generated: {manifest['downloaded']}/{len(all_requests)}")
    return manifest


def merge(base, tts, output):
    manifest = v3.read(tts)
    if (
        manifest.get("schemaVersion") != SCHEMA
        or manifest.get("sampleOnly") is not False
    ):
        raise ValueError("Generate the full fallback batch before merge")
    wanted = {r.id: asdict(r) for r in unresolved(base)}
    rows = manifest["items"]
    if (
        len(rows) != len(wanted)
        or {row["request"]["id"]: row["request"] for row in rows} != wanted
    ):
        raise ValueError("Fallback does not cover all unresolved requests")
    if any(
        row.get("audioSourceType") != "TTS"
        or row.get("selected", {}).get("provider") != "KOKORO_TTS"
        or row["downloadStatus"] not in {"DOWNLOADED", "FAILED"}
        for row in rows
    ):
        raise ValueError("Invalid fallback provenance")
    v4.merge(base, tts, output, schema=SCHEMA, pipeline_version=5)
    combined = v3.read(output / "manifest.json")
    native = synthetic = 0
    for row in combined["items"]:
        if row["downloadStatus"] != "DOWNLOADED":
            continue
        if row.get("audioSourceType") == "TTS":
            synthetic += 1
        else:
            native += 1
    print(
        f"Native: {native}; TTS: {synthetic}; unresolved: {len(combined['items']) - native - synthetic}"
    )


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="action", required=True)
    generate = commands.add_parser("generate")
    generate.add_argument("--base", type=Path, required=True)
    generate.add_argument("--output", type=Path, required=True)
    generate.add_argument("--voice", choices=sorted(CANDIDATE_VOICES), default="zf_001")
    generate.add_argument("--speed", type=float, default=0.8)
    generate.add_argument("--device", choices=["cpu", "cuda"], default="cpu")
    generate.add_argument("--model-cache", type=Path)
    generate.add_argument("--limit", type=int)
    generate.add_argument("--confirm-license", action="store_true")
    combine = commands.add_parser("merge")
    combine.add_argument("--base", type=Path, required=True)
    combine.add_argument("--tts", type=Path, required=True)
    combine.add_argument("--output", type=Path, required=True)
    args = parser.parse_args(argv)
    try:
        if args.action == "merge":
            merge(args.base, args.tts, args.output)
            return 0
        if not args.confirm_license:
            raise PipelineError(
                "Confirm permission to use source text with --confirm-license"
            )
        v3.protect(args.output, [args.base])
        if not unresolved(args.base):
            print("No unresolved vocabulary; no TTS required")
            return 0
        provider = KokoroProvider(
            args.voice, args.device, cache_dir=args.model_cache, speed=args.speed
        )
        result = supplement(
            args.base, args.output, provider, Mp3Encoder(), limit=args.limit
        )
        return int(bool(result["failed"]))
    except (PipelineError, OSError, ValueError, TypeError, KeyError) as exc:
        print(f"Error: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
