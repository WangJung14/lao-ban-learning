"""Character preparation and explicitly authorized API ingestion."""

import argparse
from pathlib import Path

from .character_analysis import analyze
from .character_ingest_cli import add_ingest_commands, ingest_command
from .character_enrichment import enrich
from .character_sources import build_index
from .reader import read_json
from .media.hybrid.manifest import ordinary_path
from .reports import write_json


def add_character_commands(commands) -> None:
    root = commands.add_parser("character")
    actions = root.add_subparsers(dest="character_action", required=True)
    add_ingest_commands(actions)
    for action in ("extract", "index-sources", "enrich"):
        command = actions.add_parser(action)
        command.add_argument("--input", type=Path, required=True)
        command.add_argument("--output", type=Path, required=True)
        if action == "index-sources":
            command.add_argument("--dictionary", type=Path, required=True)
            command.add_argument("--dictionary-version", required=True)
            command.add_argument("--unihan", type=Path, nargs="+", required=True)
            command.add_argument("--unihan-version", required=True)
            command.add_argument("--strokes", type=Path, required=True)
            command.add_argument("--stroke-version", required=True)
            command.add_argument("--vietnamese", type=Path)
            command.add_argument("--vietnamese-version")
            command.add_argument("--vietnamese-reference")
        elif action == "enrich":
            command.add_argument("--index", type=Path, required=True)


def character_command(args: argparse.Namespace) -> int:
    if args.character_action not in {"extract", "index-sources", "enrich"}:
        return ingest_command(args)
    inventory = analyze(args.input)
    if args.character_action == "extract":
        result, filename = inventory, "inventory.json"
    elif args.character_action == "index-sources":
        result, filename = build_index(inventory, args), "source-index.json"
    else:
        _, index = read_json(ordinary_path(args.index))
        result, filename = enrich(inventory, index), "enrichment.json"
    args.output.mkdir(parents=True, exist_ok=False)
    write_json(args.output / filename, result)
    print(
        f"Words: {inventory['wordCount']}; "
        f"unique Han: {inventory['uniqueCharacterCount']}; "
        f"Han occurrences: {inventory['hanOccurrenceCount']}"
    )
    if "statusCounts" in result:
        print(f"Enrichment: {result['statusCounts']}")
    print("Contextual readings require review; no backend writes.")
    return 0
