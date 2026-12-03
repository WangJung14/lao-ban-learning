"""Index explicit local source files for the requested Han characters only."""

import hashlib
import json
import re
from pathlib import Path

from .characters import HAN
from .dataset import PipelineError
from .media.hybrid.manifest import ordinary_path
from .reader import read_json, reject_constant, unique_object

MAX_LINE = 1024 * 1024
MAX_SOURCE = 100 * 1024 * 1024
MAX_STROKE = 512 * 1024
PROPERTIES = {
    "kMandarin",
    "kTraditionalVariant",
    "kTotalStrokes",
    "kVietnamese",
    "kRSUnicode",
}


def source_lines(path: Path, digest):
    total = 0
    with ordinary_path(path).open("rb") as stream:
        while line := stream.readline(MAX_LINE + 1):
            total += len(line)
            if len(line) > MAX_LINE or total > MAX_SOURCE:
                raise PipelineError("Character source exceeds bounded input size")
            digest.update(line)
            try:
                decoded = line.decode("utf-8-sig" if total == len(line) else "utf-8")
            except UnicodeDecodeError:
                raise PipelineError("Character source must be valid UTF-8") from None
            yield decoded


def require_text(value, label):
    if not isinstance(value, str) or not value.strip():
        raise PipelineError(f"Invalid {label}")
    return value.strip()


def dictionary_index(path: Path, targets: set[str]) -> tuple[dict, str]:
    digest = hashlib.sha256()
    entries = {}
    for line in source_lines(path, digest):
        if not line.strip():
            continue
        try:
            row = json.loads(
                line, object_pairs_hook=unique_object, parse_constant=reject_constant
            )
        except (ValueError, RecursionError):
            raise PipelineError("Invalid dictionary JSON line") from None
        if not isinstance(row, dict):
            raise PipelineError("Invalid dictionary row")
        char = require_text(row.get("character"), "dictionary character")
        if char not in targets:
            continue
        if char in entries:
            raise PipelineError("Duplicate target in character dictionary")
        readings = row.get("pinyin", [])
        radical = row.get("radical")
        definition = row.get("definition")
        if radical is not None and not isinstance(radical, str):
            raise PipelineError("Invalid dictionary radical")
        if definition is not None and not isinstance(definition, str):
            raise PipelineError("Invalid dictionary definition")
        if not isinstance(readings, list) or any(
            not isinstance(p, str) or not p.strip() for p in readings
        ):
            raise PipelineError("Invalid dictionary pinyin array")
        entries[char] = {
            "pinyin": sorted({p.strip() for p in readings}),
            "radical": (radical or "").strip(),
            "definitionEn": (definition or "").strip(),
        }
    return entries, digest.hexdigest()


def unihan_index(paths: list[Path], targets: set[str]) -> tuple[dict, list]:
    entries = {}
    evidence = []
    for path in paths:
        digest = hashlib.sha256()
        for line in source_lines(path, digest):
            if not line.strip() or line.startswith("#"):
                continue
            fields = line.rstrip("\r\n").split("\t")
            if len(fields) != 3 or not re.fullmatch(r"U\+[0-9A-F]{4,6}", fields[0]):
                raise PipelineError("Invalid Unihan TSV row")
            codepoint = int(fields[0][2:], 16)
            if codepoint > 0x10FFFF or 0xD800 <= codepoint <= 0xDFFF:
                raise PipelineError("Invalid Unihan code point")
            char = chr(codepoint)
            key, value = fields[1:]
            if not key.strip() or not value.strip():
                raise PipelineError("Empty Unihan property or value")
            if char in targets and key in PROPERTIES:
                props = entries.setdefault(char, {})
                values = props.setdefault(key, [])
                if value not in values:
                    values.append(value)
        evidence.append({"file": path.name, "sha256": digest.hexdigest()})
    for props in entries.values():
        for values in props.values():
            values.sort()
    return entries, evidence


def stroke_candidate(path: Path) -> dict:
    parent = ordinary_path(path.parent, directory=True)
    path = parent / path.name
    try:
        path.lstat()
    except FileNotFoundError:
        return {"status": "MISSING"}
    with ordinary_path(path).open("rb") as stream:
        raw = stream.read(MAX_STROKE + 1)
    if len(raw) > MAX_STROKE:
        return {"status": "INVALID", "reason": "SIZE_LIMIT"}
    evidence = {"sha256": hashlib.sha256(raw).hexdigest(), "sizeBytes": len(raw)}
    try:
        data = json.loads(
            raw.decode("utf-8"),
            object_pairs_hook=unique_object,
            parse_constant=reject_constant,
        )
        strokes = data["strokes"]
        medians = data["medians"]
        if (
            not isinstance(strokes, list)
            or not isinstance(medians, list)
            or not 1 <= len(strokes) <= 64
            or len(strokes) != len(medians)
            or any(not isinstance(s, str) or not s.strip() for s in strokes)
            or any(not isinstance(m, list) or not m for m in medians)
        ):
            raise ValueError
    except (KeyError, TypeError, ValueError, RecursionError):
        return {**evidence, "status": "INVALID", "reason": "BASIC_STRUCTURE"}
    return {**evidence, "status": "CANDIDATE", "strokeCount": len(strokes)}


def build_index(inventory: dict, args) -> dict:
    targets = {item["hanzi"] for item in inventory["characters"]}
    if any(not HAN.fullmatch(char) for char in targets):
        raise PipelineError("Invalid Han target")
    dictionary, digest = dictionary_index(args.dictionary, targets)
    unihan, unihan_files = unihan_index(args.unihan, targets)
    strokes = ordinary_path(args.strokes, directory=True)
    vietnamese = {}
    vietnamese_source = None
    if not args.vietnamese and (
        getattr(args, "vietnamese_version", None)
        or getattr(args, "vietnamese_reference", None)
    ):
        raise PipelineError("Vietnamese metadata options require a source file")
    if args.vietnamese:
        raw, vietnamese = read_json(ordinary_path(args.vietnamese))
        if not isinstance(vietnamese, dict):
            raise PipelineError("Vietnamese source must be a character-keyed object")
        vietnamese_source = {
            "version": require_text(args.vietnamese_version, "Vietnamese version"),
            "reference": require_text(
                args.vietnamese_reference, "Vietnamese reference"
            ),
            "sha256": hashlib.sha256(raw).hexdigest(),
        }
    return {
        "schemaVersion": "character-source-index-1",
        "preparedChecksum": inventory["preparedChecksum"],
        "sources": {
            "dictionary": {
                "version": require_text(args.dictionary_version, "dictionary version"),
                "sha256": digest,
            },
            "unihan": {
                "version": require_text(args.unihan_version, "Unihan version"),
                "files": unihan_files,
            },
            "strokes": {
                "version": require_text(args.stroke_version, "stroke version"),
            },
            "vietnamese": vietnamese_source,
        },
        "entries": {
            char: {
                "dictionary": dictionary.get(char),
                "unihan": unihan.get(char, {}),
                "stroke": stroke_candidate(strokes / f"{char}.json"),
                "vietnamese": vietnamese.get(char),
            }
            for char in sorted(targets)
        },
    }
