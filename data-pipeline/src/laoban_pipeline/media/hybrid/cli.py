"""Hybrid commands: offline validation and read-only backend planning."""

import getpass
import os
from pathlib import Path

from laoban_pipeline.client import BackendClient

from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.reports import write_json
from laoban_pipeline.reader import read_json

from .manifest import checksum, inspect_manifest, ordinary_path
from .reconciliation import read_mapping, reconcile


def add_hybrid_commands(actions) -> None:
    hybrid = actions.add_parser("hybrid", help="Hybrid audio ingestion")
    commands = hybrid.add_subparsers(dest="hybrid_action", required=True)
    validate = commands.add_parser("validate")
    input_options(validate)
    plan = commands.add_parser("plan")
    input_options(plan)
    plan.add_argument("--mappings", type=Path, required=True)
    plan.add_argument("--source", required=True)
    plan.add_argument("--level-id", required=True)
    plan.add_argument("--draft-id", required=True)
    plan.add_argument("--base-url", default="http://127.0.0.1:8080")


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
    inputs = [args.prepared, args.manifest]
    if args.hybrid_action == "plan":
        inputs.append(args.mappings)
    folder = report_directory(args.output, *inputs)
    write_json(folder / "validation.json", report)
    print(
        f"Valid audio: {report['validAudio']}/{report['totalVocabulary']}; "
        f"native: {report['native']}; TTS: {report['tts']}; "
        f"errors: {len(report['errors'])}"
    )
    print(f"Validation report: {folder / 'validation.json'}")
    print("Offline only; no quality or rights approval.")
    if not report["valid"]:
        return 1
    if args.hybrid_action == "validate":
        return 0
    from laoban_pipeline.client import uuid_text

    read_mapping(report, args.mappings, uuid_text(args.draft_id), args.source)
    uuid_text(args.level_id)
    with BackendClient(args.base_url) as client:
        email = os.environ.get("LAOBAN_ADMIN_EMAIL") or input("ADMIN email: ").strip()
        password = os.environ.get("LAOBAN_ADMIN_PASSWORD") or getpass.getpass(
            "ADMIN password: "
        )
        client.login(email, password)
        del password
        plan = reconcile(
            client, report, args.mappings, args.source, args.level_id, args.draft_id
        )
    # Refuse to report a usable snapshot if source inputs changed while planning.
    for path, key in (
        (args.prepared, "preparedChecksum"),
        (args.manifest, "manifestChecksum"),
    ):
        if checksum(read_json(ordinary_path(path))[0]) != report[key]:
            raise PipelineError("Input changed while planning")
    write_json(folder / "source-reconciliation.json", plan)
    print(f"Mapped vocabulary: {plan['mapped']}/{plan['totalVocabulary']}")
    print(f"Plan report: {folder / 'source-reconciliation.json'}")
    print("Read-only snapshot; no media or content writes were sent.")
    return 0 if plan["valid"] else 1
