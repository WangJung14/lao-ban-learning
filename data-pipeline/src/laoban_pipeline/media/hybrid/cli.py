"""Hybrid commands: offline validation and read-only backend planning."""

from pathlib import Path

from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.reports import write_json

from .manifest import inspect_manifest, ordinary_path


def add_hybrid_commands(actions) -> None:
    hybrid = actions.add_parser("hybrid", help="Hybrid audio ingestion")
    commands = hybrid.add_subparsers(dest="hybrid_action", required=True)
    validate = commands.add_parser("validate")
    input_options(validate)


def input_options(command) -> None:
    command.add_argument("--prepared", type=Path, required=True)
    command.add_argument("--manifest", type=Path, required=True)
    command.add_argument("--id-mode", choices=["raw", "hashed"], required=True)
    command.add_argument("--output", type=Path, required=True)


def report_directory(output: Path, *inputs: Path) -> Path:
    # Require a new directory and an already-existing, ordinary parent.
    parent = ordinary_path(output.parent, directory=True)
    destination = parent / output.name
    if any(destination.is_relative_to(path.resolve().parent) for path in inputs):
        raise PipelineError("Report directory must be outside input directories")
    destination.mkdir(exist_ok=False)
    return destination


def hybrid_command(args) -> int:
    report = inspect_manifest(args.prepared, args.manifest, args.id_mode)
    folder = report_directory(args.output, args.prepared, args.manifest)
    write_json(folder / "validation.json", report)
    print(
        f"Valid audio: {report['validAudio']}/{report['totalVocabulary']}; "
        f"native: {report['native']}; TTS: {report['tts']}; "
        f"errors: {len(report['errors'])}"
    )
    print(f"Validation report: {folder / 'validation.json'}")
    print("Offline only; no quality or rights approval.")
    return 0 if report["valid"] else 1
