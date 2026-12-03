"""CLI for reviewed character metadata, stroke and contextual links."""

import getpass
import os
from pathlib import Path

from .character_analysis import analyze
from .character_curation import curate, prefill_context
from .character_enrichment import enrich
from .character_import import CharacterClient, import_metadata, prepare_review
from .character_links import associate_words, vocabulary_validation
from .character_media import (
    CharacterMediaClient,
    associate_strokes,
    bind_stroke,
    review_queue,
    upload_strokes,
)
from .character_stroke import load_manifest, preflight
from .character_verification import verify_coverage
from .characters import HAN
from .dataset import PipelineError
from .media.hybrid.checkpoint import HybridCheckpoint, fingerprint
from .media.hybrid.cli import report_directory
from .media.hybrid.manifest import checksum, ordinary_path
from .media.hybrid.review import review_apply
from .payloads import parse_prepared
from .reader import read_json
from .reports import write_json

ONLINE = {
    "import-metadata",
    "upload-strokes",
    "stroke-review-export",
    "stroke-review-apply",
    "associate-strokes",
    "associate-words",
    "verify-coverage",
}
MEDIA = ONLINE - {"import-metadata"}


def add_ingest_commands(actions):
    for action in (
        "metadata-review-template",
        "curate-candidates",
        "prefill-context",
        "review-plan",
        "stroke-preflight",
        "context-review-template",
        *sorted(ONLINE),
    ):
        command = actions.add_parser(action)
        command.add_argument("--input", type=Path, required=True)
        command.add_argument("--index", type=Path, required=True)
        command.add_argument("--output", type=Path, required=True)
        if action not in {"metadata-review-template", "curate-candidates"}:
            command.add_argument("--metadata-review", type=Path, required=True)
        if action == "curate-candidates":
            command.add_argument("--glossary", type=Path)
        if action == "prefill-context":
            command.add_argument("--candidates", type=Path, required=True)
        if action == "stroke-preflight":
            command.add_argument("--strokes", type=Path, required=True)
        if action == "stroke-preflight" or action in MEDIA:
            command.add_argument("--storage-permissions", type=Path, required=True)
        if action in MEDIA:
            command.add_argument("--manifest", type=Path, required=True)
        if action in ONLINE:
            command.add_argument("--base-url", default="http://127.0.0.1:8080")
            command.add_argument("--level-id", required=True)
            command.add_argument("--draft-id", required=True)
            if action != "verify-coverage":
                command.add_argument("--checkpoint", type=Path, required=True)
        if action == "upload-strokes":
            command.add_argument("--retry-terminal", action="store_true")
        if action == "stroke-review-apply":
            command.add_argument("--decisions", type=Path, required=True)
        if action in {"associate-words", "verify-coverage"}:
            command.add_argument("--stroke-result", type=Path, required=True)
            command.add_argument("--mappings", type=Path, required=True)
            command.add_argument("--source", required=True)
            command.add_argument("--context-review", type=Path, required=True)
        if action == "verify-coverage":
            command.add_argument("--task06-report", type=Path, required=True)
            command.add_argument("--scope", choices=("sample", "full"), default="full")
    status = actions.add_parser("ingest-status")
    status.add_argument("--checkpoint", type=Path, required=True)


def metadata_template(args):
    inventory = analyze(ordinary_path(args.input))
    _, index = read_json(ordinary_path(args.index))
    return template_from_report(enrich(inventory, index))


def template_from_report(report):
    rows = []
    for item in report["characters"]:
        candidate = item["metadataCandidates"]
        rows.append(
            {
                "hanzi": item["hanzi"],
                "approved": False,
                "evidence": "",
                "expectedRevisionNo": None,
                "metadata": {
                    "traditional": "",
                    "readings": [
                        {"pinyin": reading["pinyin"], "meaningVi": ""}
                        for reading in candidate["readings"]
                    ],
                    "strokeCount": None,
                    "radical": "",
                    "meaningVi": "",
                    "notes": "",
                },
                "candidates": candidate,
                "missing": item["missing"],
                "conflicts": item["conflicts"],
            }
        )
    return {
        "schemaVersion": "character-metadata-review-1",
        "enrichmentFingerprint": fingerprint(report),
        "items": rows,
    }


def context_template(args, plan):
    validation = vocabulary_validation(args.input, plan)
    rows = []
    for item in validation["items"]:
        positions = [
            (position, char)
            for position, char in enumerate(item["hanzi"])
            if HAN.fullmatch(char)
        ]
        if not positions or any(char not in plan["items"] for _, char in positions):
            continue
        rows.append(
            {
                "sourceId": item["sourceId"],
                "hanzi": item["hanzi"],
                "pinyin": item["pinyin"],
                "approved": False,
                "readings": [
                    {
                        "position": position,
                        "hanzi": char,
                        "reading": "",
                        "evidence": "",
                        "candidates": [
                            entry["pinyin"]
                            for entry in plan["items"][char]["metadata"]["readings"]
                        ],
                    }
                    for position, char in positions
                ],
            }
        )
    return {
        "schemaVersion": "character-context-review-1",
        "planFingerprint": fingerprint(plan),
        "items": rows,
    }


def authenticate(client):
    email = os.environ.get("LAOBAN_ADMIN_EMAIL") or input("ADMIN email: ").strip()
    password = os.environ.get("LAOBAN_ADMIN_PASSWORD") or getpass.getpass("Password: ")
    client.login(email, password)


def ingest_command(args):
    action = args.character_action
    if action == "ingest-status":
        ordinary_path(args.checkpoint)
        with HybridCheckpoint(args.checkpoint) as store:
            store.require_run()
            print(store.summary())
        return 0
    inputs = [args.input, args.index]
    for name in (
        "metadata_review",
        "storage_permissions",
        "manifest",
        "decisions",
        "stroke_result",
        "mappings",
        "context_review",
        "task06_report",
        "glossary",
        "candidates",
    ):
        value = getattr(args, name, None)
        if value is not None:
            inputs.append(value)
    if action == "stroke-preflight":
        root = ordinary_path(args.strokes, directory=True)
        if args.output.absolute().is_relative_to(root):
            raise PipelineError("Output must be outside stroke source directory")
    folder = report_directory(args.output, *inputs)
    if action == "curate-candidates":
        inventory = analyze(ordinary_path(args.input))
        _, index = read_json(ordinary_path(args.index))
        report = enrich(inventory, index)
        raw, document = read_json(ordinary_path(args.input))
        if checksum(raw) != report["preparedChecksum"]:
            raise PipelineError("Prepared dataset changed during curation")
        _, records, _ = parse_prepared(document)
        glossary = {
            "schemaVersion": "character-curation-glossary-1",
            "enrichmentFingerprint": fingerprint(report),
            "items": {},
        }
        if args.glossary:
            _, glossary = read_json(ordinary_path(args.glossary))
        try:
            metadata, context, summary = curate(
                records, report, template_from_report(report), glossary
            )
        except (KeyError, TypeError, AttributeError, ValueError, RecursionError):
            raise PipelineError("Invalid curation input structure") from None
        for name, value in (
            ("metadata-candidates.json", metadata),
            ("context-candidates.json", context),
            ("curation-summary.json", summary),
        ):
            write_json(folder / name, value)
        print(
            f"Character candidates: {summary['characters']}; proposed positions: {summary['proposedPositions']}; no approvals or backend writes"
        )
        return 0
    if action == "verify-coverage":
        try:
            plan = prepare_review(args.input, args.index, args.metadata_review)
            result = verify_online(args, plan)
        except (
            PipelineError,
            OSError,
            ValueError,
            KeyError,
            TypeError,
            AttributeError,
            KeyboardInterrupt,
        ) as exc:
            write_json(
                folder / "verify-coverage.json",
                {
                    "schemaVersion": "character-coverage-1",
                    "completed": False,
                    "scopePassed": False,
                    "fullAcceptance": False,
                    "reason": "Verification interrupted or invalid input/scope; inspect CLI error",
                },
            )
            if isinstance(exc, (KeyError, TypeError, AttributeError)):
                raise PipelineError(
                    "Invalid verification input or response shape"
                ) from None
            raise
    elif action == "metadata-review-template":
        result = metadata_template(args)
    else:
        plan = prepare_review(args.input, args.index, args.metadata_review)
        if action == "review-plan":
            result = {"planFingerprint": fingerprint(plan), **plan}
        elif action == "context-review-template":
            result = context_template(args, plan)
        elif action == "prefill-context":
            _, candidates = read_json(ordinary_path(args.candidates))
            try:
                result = prefill_context(
                    context_template(args, plan), candidates, plan["preparedChecksum"]
                )
            except (KeyError, TypeError, AttributeError, ValueError, RecursionError):
                raise PipelineError("Invalid contextual candidate structure") from None
        elif action == "stroke-preflight":
            result = preflight(plan, args.strokes, args.storage_permissions, folder)
            write_json(folder / "manifest.json", result)
            print(f"Stroke preflight: {len(result['items'])}; no backend writes")
            return 0
        else:
            result = online(args, action, plan)
    write_json(folder / (action + ".json"), result)
    print(f"Character {action}: completed; inspect report {folder}")
    if action == "verify-coverage":
        print(
            f"Scope passed: {result['scopePassed']}; full acceptance: {result['fullAcceptance']}"
        )
        return 0 if result["scopePassed"] else 1
    return 0


def online(args, action, plan):
    manifest = None
    if action in MEDIA:
        manifest = load_manifest(plan, args.manifest, args.storage_permissions)
    client_type = CharacterMediaClient if action in MEDIA else CharacterClient
    level, draft = args.level_id, args.draft_id
    with (
        client_type(args.base_url) as client,
        HybridCheckpoint(args.checkpoint) as store,
    ):
        authenticate(client)
        if action == "import-metadata":
            return import_metadata(client, store, plan, level, draft)
        if action == "upload-strokes":
            return upload_strokes(
                client,
                store,
                plan,
                manifest,
                args.manifest.absolute().parent,
                level,
                draft,
                retry=args.retry_terminal,
            )
        if action == "associate-words":
            _, result = read_json(ordinary_path(args.stroke_result))
            return associate_words(
                client,
                store,
                plan,
                manifest,
                result,
                args.input,
                args.mappings,
                args.source,
                level,
                draft,
                args.context_review,
            )
        bind_stroke(client, store, plan, manifest, level, draft)
        if action == "stroke-review-export":
            return review_queue(client, store)
        if action == "stroke-review-apply":
            return review_apply(
                client, store, {"levelId": level, "draftId": draft}, args.decisions
            )
        if action == "associate-strokes":
            return associate_strokes(client, store, plan, manifest, level, draft)
        raise PipelineError("Unsupported character action")


def verify_online(args, plan):
    manifest = load_manifest(plan, args.manifest, args.storage_permissions)
    _, result = read_json(ordinary_path(args.stroke_result))
    with CharacterMediaClient(args.base_url) as client:
        authenticate(client)
        return verify_coverage(
            client,
            plan,
            manifest,
            result,
            args.input,
            args.mappings,
            args.source,
            args.level_id,
            args.draft_id,
            args.context_review,
            args.task06_report,
            scope=args.scope,
        )
