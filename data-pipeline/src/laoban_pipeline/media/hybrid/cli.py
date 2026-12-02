"""Hybrid import CLI with explicit storage and review permissions."""

import getpass
import os
from pathlib import Path

from laoban_pipeline.client import BackendClient, uuid_text
from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.reader import read_json
from laoban_pipeline.reports import write_json

from .association import associate
from .checkpoint import HybridCheckpoint
from .client import MediaClient
from .manifest import checksum, inspect_manifest, ordinary_path
from .reconciliation import read_mapping, reconcile
from .review import review_apply, review_export
from .upload import batch_upload, declarations, run_identity
from .verification import verify


def add_hybrid_commands(actions) -> None:
    hybrid = actions.add_parser("hybrid", help="Hybrid audio ingestion")
    commands = hybrid.add_subparsers(dest="hybrid_action", required=True)
    validate = commands.add_parser("validate")
    input_options(validate)
    for action in (
        "plan",
        "upload",
        "resume",
        "review-export",
        "review-apply",
        "associate",
        "verify",
    ):
        command = commands.add_parser(action)
        input_options(command)
        command.add_argument("--mappings", type=Path, required=True)
        command.add_argument("--source", required=True)
        command.add_argument("--level-id", required=True)
        command.add_argument("--draft-id", required=True)
        command.add_argument("--base-url", default="http://127.0.0.1:8080")
        if action != "plan":
            command.add_argument("--authorization", type=Path, required=True)
            command.add_argument("--checkpoint", type=Path, required=True)
            if action in {"upload", "resume"}:
                command.add_argument("--retry-terminal", action="store_true")
            if action == "review-apply":
                command.add_argument("--decisions", type=Path, required=True)
    status = commands.add_parser("status")
    status.add_argument("--checkpoint", type=Path, required=True)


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
    if args.hybrid_action == "status":
        ordinary_path(args.checkpoint)
        with HybridCheckpoint(args.checkpoint) as store:
            store.require_run()
            summary = store.summary()
        print(
            f"Verified assets: {summary['verifiedAssets']}/{summary['total']}; "
            f"errors: {summary['errors']}; "
            f"associated (local snapshot): {summary['associatedLocal']}"
        )
        for item in summary["items"]:
            if item["error"]:
                print(f"{item['source_id']}: {item['error']}")
        return 0

    def progress(done, total, errors):
        if done == total or done % 25 == 0:
            print(f"Validating {done}/{total}; errors: {errors}", flush=True)

    report = inspect_manifest(
        args.prepared, args.manifest, args.id_mode, progress=progress
    )
    inputs = [args.prepared, args.manifest]
    if args.hybrid_action != "validate":
        inputs.append(args.mappings)
    if args.hybrid_action not in {"validate", "plan"}:
        inputs.append(args.authorization)
    if args.hybrid_action == "review-apply":
        inputs.append(args.decisions)
    folder = report_directory(args.output, *inputs)
    write_json(folder / "validation.json", report)
    print(
        f"Valid audio: {report['validAudio']}/{report['totalVocabulary']}; "
        f"native: {report['native']}; TTS: {report['tts']}; "
        f"errors: {len(report['errors'])}"
    )
    print(f"Validation report: {folder / 'validation.json'}")
    print("Technical validation only; no quality or rights approval.")
    if not report["valid"]:
        return 1
    if args.hybrid_action == "validate":
        return 0
    read_mapping(report, args.mappings, uuid_text(args.draft_id), args.source)
    uuid_text(args.level_id)
    factory = BackendClient if args.hybrid_action == "plan" else MediaClient
    with factory(args.base_url) as client:
        email = os.environ.get("LAOBAN_ADMIN_EMAIL") or input("ADMIN email: ").strip()
        password = os.environ.get("LAOBAN_ADMIN_PASSWORD") or getpass.getpass(
            "ADMIN password: "
        )
        client.login(email, password)
        del password
        plan = reconcile(
            client, report, args.mappings, args.source, args.level_id, args.draft_id
        )
        if args.hybrid_action != "plan":
            if not plan["valid"]:
                write_json(folder / "source-reconciliation.json", plan)
                return 1
            authorized = declarations(plan, args.authorization)
            if args.hybrid_action != "upload":
                ordinary_path(args.checkpoint)
            checkpoint_parent = ordinary_path(args.checkpoint.parent, directory=True)
            checkpoint_path = checkpoint_parent / args.checkpoint.name
            if any(
                checkpoint_path.is_relative_to(path.resolve().parent) for path in inputs
            ):
                raise PipelineError("Checkpoint must be outside input directories")
            for path, key in (
                (args.prepared, "preparedChecksum"),
                (args.manifest, "manifestChecksum"),
                (args.mappings, "mappingChecksum"),
            ):
                if checksum(read_json(ordinary_path(path))[0]) != plan[key]:
                    raise PipelineError("Input changed while planning")
            write_json(folder / "source-reconciliation.json", plan)
            with HybridCheckpoint(checkpoint_path) as store:
                if args.hybrid_action != "upload":
                    store.require_run()
                store.bind(run_identity(plan), authorized)
                if args.hybrid_action == "review-export":
                    review_export(client, store, plan, folder)
                    return 0
                if args.hybrid_action == "review-apply":
                    result = review_apply(client, store, plan, args.decisions)
                    write_json(folder / "review-results.json", result)
                    return 0
                if args.hybrid_action == "associate":
                    result = associate(client, store, plan)
                    write_json(folder / "association-results.json", result)
                    return 0 if result["verified"] == result["total"] else 1
                if args.hybrid_action == "verify":
                    result = verify(
                        client,
                        store,
                        plan,
                        authorized,
                        args.manifest.resolve().parent,
                        folder,
                    )
                    return 0 if result["scopePassed"] else 1
                try:
                    batch_upload(
                        client,
                        store,
                        plan,
                        authorized,
                        args.manifest.resolve().parent,
                        retry_terminal=args.retry_terminal,
                    )
                finally:
                    write_json(folder / "upload-results.json", store.summary())
            print("Authorized assets uploaded; review and rights are not approved.")
            return 0
    # Refuse to report a usable snapshot if source inputs changed while planning.
    for path, key in (
        (args.prepared, "preparedChecksum"),
        (args.manifest, "manifestChecksum"),
    ):
        if checksum(read_json(ordinary_path(path))[0]) != report[key]:
            raise PipelineError("Input changed while planning")
    write_json(folder / "source-reconciliation.json", plan)
    if plan["valid"]:
        write_json(
            folder / "storage-authorization-template.json",
            {
                "schemaVersion": "hybrid-storage-authorization-1",
                "manifestChecksum": plan["manifestChecksum"],
                "items": [
                    {
                        "sourceId": item["sourceId"],
                        "sha256": item["sha256"],
                        "allowStorage": False,
                        "licenseReference": "",
                        "evidence": "",
                    }
                    for item in plan["items"]
                ],
            },
        )
    print(f"Mapped vocabulary: {plan['mapped']}/{plan['totalVocabulary']}")
    print(f"Plan report: {folder / 'source-reconciliation.json'}")
    print("Read-only snapshot; no media or content writes were sent.")
    return 0 if plan["valid"] else 1
