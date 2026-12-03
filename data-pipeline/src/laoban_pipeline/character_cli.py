"""Offline character preparation commands; never contact the backend."""

import argparse
from pathlib import Path

from .character_analysis import analyze
from .reports import write_json


def add_character_commands(commands) -> None:
    root = commands.add_parser("character")
    actions = root.add_subparsers(dest="character_action", required=True)
    extract = actions.add_parser("extract")
    extract.add_argument("--input", type=Path, required=True)
    extract.add_argument("--output", type=Path, required=True)


def character_command(args: argparse.Namespace) -> int:
    result = analyze(args.input)
    args.output.mkdir(parents=True, exist_ok=False)
    write_json(args.output / "inventory.json", result)
    print(
        f"Words: {result['wordCount']}; "
        f"unique Han: {result['uniqueCharacterCount']}; "
        f"Han occurrences: {result['hanOccurrenceCount']}"
    )
    print("Contextual readings require review; no backend writes.")
    return 0
