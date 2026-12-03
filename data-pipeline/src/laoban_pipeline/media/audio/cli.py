"""Audio spike commands. Model weights are fetched only on explicit setup."""

import argparse
import json
from pathlib import Path

from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.media.hybrid.cli import add_hybrid_commands, hybrid_command

from .encoding import Mp3Encoder
from .generator import generate_batch
from .kokoro_provider import CANDIDATE_VOICES, KokoroProvider, model_files
from .models import AudioRequest
from .native import add_native_commands, native_command
from .requests import read_requests


def add_media_commands(commands) -> None:
    media = commands.add_parser("media", help="Local media preparation")
    actions = media.add_subparsers(dest="media_action", required=True)

    setup = actions.add_parser("setup-model")
    setup.add_argument("--provider", choices=["kokoro"], default="kokoro")
    setup.add_argument("--voice", choices=sorted(CANDIDATE_VOICES), default="zf_001")
    setup.add_argument("--model-cache", type=Path)
    setup.add_argument("--device", choices=["cpu", "cuda"], default="cpu")

    generate = actions.add_parser("generate-audio")
    source = generate.add_mutually_exclusive_group(required=True)
    source.add_argument("--input", type=Path)
    source.add_argument("--text")
    generate.add_argument("--pinyin")
    generate.add_argument("--phonemes")
    generate.add_argument("--provider", choices=["kokoro"], default="kokoro")
    generate.add_argument("--voice", choices=sorted(CANDIDATE_VOICES), default="zf_001")
    generate.add_argument("--device", choices=["cpu", "cuda"], default="cpu")
    generate.add_argument("--model-cache", type=Path)
    generate.add_argument("--output", type=Path, required=True)
    generate.add_argument(
        "--resume", action="store_true", help="Reuse verified cache (default)"
    )
    generate.add_argument("--confirm-license", action="store_true")

    validate = actions.add_parser("validate-audio")
    validate.add_argument("--input", type=Path, required=True)
    add_native_commands(actions)
    add_hybrid_commands(actions)


def generation_requests(args) -> list[AudioRequest]:
    if args.input:
        if args.pinyin is not None or args.phonemes is not None:
            raise PipelineError("Pinyin and phonemes are single-text options")
        return read_requests(args.input)
    if not args.pinyin:
        raise PipelineError("Single-text generation requires expected Pinyin")
    return [AudioRequest("single", args.text, args.pinyin, phonemes=args.phonemes)]


def generate_command(args) -> int:
    if not args.confirm_license:
        raise PipelineError(
            "Confirm permission to use source text with --confirm-license"
        )
    requests = generation_requests(args)
    if args.input:
        source = args.input.resolve()
        if source == (args.output / "manifest.json").resolve():
            raise PipelineError("Output would overwrite source")
        if args.output.resolve() == source:
            raise PipelineError("Output must be a directory")
    encoder = Mp3Encoder()
    provider = KokoroProvider(args.voice, args.device, cache_dir=args.model_cache)
    result = generate_batch(requests, provider, encoder, args.output)
    print(f"Generated: {result['generated']}, failed: {result['failed']}")
    print(f"Review manifest: {args.output / 'manifest.json'}")
    return 1 if result["failed"] else 0


def validate_command(args) -> int:
    encoder = Mp3Encoder()
    if args.input.is_file():
        paths = [args.input]
    else:
        folder = args.input / "clips"
        paths = sorted((folder if folder.is_dir() else args.input).glob("*.mp3"))
    if not paths:
        raise PipelineError("No MP3 files found")
    failed = 0
    for path in paths:
        try:
            metrics = encoder.validate(path)
            print(f"{path.name}: {metrics.duration_seconds:.2f}s, technical PASS")
        except (PipelineError, OSError):
            failed += 1
            print(f"{path.name}: technical FAIL")
    print("Technical validation is not pronunciation approval.")
    return 1 if failed else 0


def media_command(args: argparse.Namespace) -> int:
    if args.media_action == "setup-model":
        paths = model_files(args.voice, download=True, cache_dir=args.model_cache)
        print("Pinned model weights verified.")
        print(json.dumps({key: str(value) for key, value in paths.items()}, indent=2))
        return 0
    if args.media_action == "generate-audio":
        return generate_command(args)
    if args.media_action == "validate-audio":
        return validate_command(args)
    if args.media_action == "hybrid":
        return hybrid_command(args)
    return native_command(args)
