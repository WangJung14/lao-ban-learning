"""Explicit local preparation, import, status and resume commands."""

import argparse
import getpass
import hashlib
import os
import sqlite3
from pathlib import Path
from uuid import NAMESPACE_URL, uuid5

from .character_cli import add_character_commands, character_command
from .checkpoint import Checkpoint
from .client import BackendClient, uuid_text
from .dataset import PipelineError
from .media.audio.cli import add_media_commands, media_command
from .payloads import build_batches, load_prepared
from .prepare import prepare
from .quality import DEFAULT_SCHEMA
from .reader import read_json
from .workflow import execute_run
from .source_mapping import export_mappings


def parser() -> argparse.ArgumentParser:
    root = argparse.ArgumentParser(prog="laoban-pipeline")
    commands = root.add_subparsers(dest="command", required=True)

    preparation = commands.add_parser("prepare")
    preparation.add_argument("--input", type=Path, required=True)
    preparation.add_argument("--output", type=Path, required=True)
    preparation.add_argument("--topics", type=Path)

    validation = commands.add_parser("validate")
    validation.add_argument("input", type=Path)

    importing = commands.add_parser("import")
    importing.add_argument("--input", type=Path, required=True)
    importing.add_argument("--level-id", required=True)
    importing.add_argument("--draft-id", required=True)
    importing.add_argument("--source", required=True)
    importing.add_argument("--license-reference", required=True)
    importing.add_argument("--confirm-license", action="store_true")
    importing.add_argument("--batch-size", type=int, default=1000)
    importing.add_argument("--schema", type=Path, default=DEFAULT_SCHEMA)
    importing.add_argument("--dry-run", action="store_true")
    connection_options(importing)

    resume = commands.add_parser("resume")
    resume.add_argument("--run-id", required=True)
    resume.add_argument("--retry-failed", action="store_true")
    connection_options(resume)

    mapping = commands.add_parser("source-map")
    mapping.add_argument("--run-id", required=True)
    connection_options(mapping)

    status = commands.add_parser("status")
    status.add_argument("--run-id", required=True)
    status.add_argument(
        "--checkpoint", type=Path, default=Path(".pipeline/state.sqlite")
    )
    add_character_commands(commands)
    add_media_commands(commands)
    return root


def connection_options(command: argparse.ArgumentParser) -> None:
    command.add_argument("--base-url", default="http://127.0.0.1:8080")
    command.add_argument(
        "--checkpoint", type=Path, default=Path(".pipeline/state.sqlite")
    )
    command.add_argument("--poll-timeout", type=float, default=180)
    command.add_argument(
        "--yes",
        action="store_true",
        help="Approve each validated batch only if there are no warnings",
    )


def authenticate(client: BackendClient) -> None:
    email = os.environ.get("LAOBAN_ADMIN_EMAIL") or input("ADMIN email: ").strip()
    password = os.environ.get("LAOBAN_ADMIN_PASSWORD") or getpass.getpass("Password: ")
    client.login(email, password)
    print("Authenticated ADMIN")


def approval(args):
    def approve(job: dict, diagnostics: list[dict], local_warnings: bool) -> bool:
        if any(issue.get("errors") for issue in diagnostics):
            return False
        warnings = local_warnings or bool(job.get("warningItems")) or bool(diagnostics)
        print(f"Validated items: {job['validItems']}; warnings: {warnings}")
        if warnings:
            print("Review quality report and backend diagnostics before confirming.")
        if args.yes and not warnings:
            return True
        try:
            return input("Type APPLY to commit this batch: ").strip() == "APPLY"
        except EOFError:
            return False

    return approve


def prepare_command(args) -> int:
    protected = {args.input.resolve()}
    if args.topics:
        protected.add(args.topics.resolve())
    report_folder = args.output.parent / (args.output.stem + "-reports")
    outputs = [
        args.output,
        *(
            report_folder / name
            for name in ("quality.json", "quality.csv", "characters.json")
        ),
    ]
    if any(path.resolve() in protected for path in outputs):
        raise PipelineError("Output cannot overwrite the source or topic mapping")
    dataset = prepare(args.input, args.output, args.topics)
    errors = sum(issue.severity == "ERROR" for issue in dataset.diagnostics)
    warnings = sum(issue.severity == "WARNING" for issue in dataset.diagnostics)
    print(
        f"Prepared records: {len(dataset.records)}, errors: {errors}, warnings: {warnings}"
    )
    print(f"Review reports in {args.output.parent / (args.output.stem + '-reports')}")
    return 1 if errors else 0


def validate_command(args) -> int:
    _, records, warnings = load_prepared(args.input)
    print(f"Valid records: {len(records)}; review warnings: {warnings}")
    return 0


def build_for(args, records, topics):
    return build_batches(
        records,
        uuid_text(args.draft_id),
        args.source,
        args.license_reference,
        topics,
        limit=args.batch_size,
        schema_path=args.schema,
    )


def import_command(args) -> int:
    source_checksum, records, warnings = load_prepared(args.input)
    prepared_raw, _ = read_json(args.input)
    prepared_checksum = hashlib.sha256(prepared_raw).hexdigest()
    level_id = uuid_text(args.level_id)
    draft_id = uuid_text(args.draft_id)
    if args.dry_run:
        # Placeholder topic UUIDs validate the shape, not real server relations.
        codes = {code for record in records for code in record.topic_codes}
        topics = {code: str(uuid5(NAMESPACE_URL, code)) for code in codes}
        batches = build_for(args, records, topics)
        print(f"Offline dry run: {len(records)} records, {len(batches)} batches")
        print("No requests sent; topic IDs and draft membership not verified.")
        return 0

    if not args.confirm_license:
        raise PipelineError(
            "Confirm permission to use the dataset with --confirm-license"
        )
    with BackendClient(args.base_url) as client, Checkpoint(args.checkpoint) as store:
        authenticate(client)
        client.verify_target(level_id, draft_id)
        topics = client.topic_ids(level_id, draft_id)
        batches = build_for(args, records, topics)
        run = store.create(
            client.base_url,
            client.actor_id,
            level_id,
            draft_id,
            source_checksum,
            prepared_checksum,
            warnings,
            batches,
        )
        print(f"Run ID: {run.id}", flush=True)
        return run_command(args, client, store, run)


def run_command(args, client, store, run) -> int:
    folder = args.checkpoint.parent / "reports" / run.id
    count = execute_run(
        client,
        store,
        run,
        approval(args),
        folder,
        retry_failed=getattr(args, "retry_failed", False),
        timeout=args.poll_timeout,
    )
    print(f"Import completed: {count} committed records")
    return 0


def resume_command(args) -> int:
    with BackendClient(args.base_url) as client, Checkpoint(args.checkpoint) as store:
        run = store.get(uuid_text(args.run_id))
        authenticate(client)
        return run_command(args, client, store, run)


def source_map_command(args) -> int:
    with BackendClient(args.base_url) as client, Checkpoint(args.checkpoint) as store:
        run = store.get(uuid_text(args.run_id))
        authenticate(client)
        output = args.checkpoint.parent / "reports" / run.id / "source-mappings.json"
        count = export_mappings(client, store, run, output)
        print(f"Exported source mappings: {count}")
        print(f"Local report: {output}")
    return 0


def status_command(args) -> int:
    with Checkpoint(args.checkpoint) as store:
        run = store.get(uuid_text(args.run_id))
        print(f"Saved run: {run.id} (local snapshot; use resume to reconcile)")
        for batch in store.batches(run.id):
            print(f"Batch {batch.number}: {batch.status}, job={batch.job_id or '-'}")
    return 0


def main(argv: list[str] | None = None) -> int:
    args = parser().parse_args(argv)
    handlers = {
        "prepare": prepare_command,
        "validate": validate_command,
        "import": import_command,
        "resume": resume_command,
        "status": status_command,
        "source-map": source_map_command,
        "media": media_command,
        "character": character_command,
    }
    try:
        if hasattr(args, "poll_timeout") and not 0 < args.poll_timeout <= 3600:
            raise PipelineError("Poll timeout must be between 0 and 3600 seconds")
        return handlers[args.command](args)
    except PipelineError as exc:
        print(f"Error: {exc}")
    except (OSError, sqlite3.Error, ValueError):
        print("Error: invalid local data or unavailable file/checkpoint")
    except (KeyboardInterrupt, EOFError):
        print("Interrupted; use the saved run ID to resume if one was created.")
        return 130
    return 1
