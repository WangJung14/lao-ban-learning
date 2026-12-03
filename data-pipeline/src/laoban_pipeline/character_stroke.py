"""Offline, content-addressed stroke preflight with explicit storage permission."""

import json
import math
import re

from .character_import import positive, reviewed_text
from .dataset import PipelineError
from .media.hybrid.checkpoint import fingerprint
from .media.hybrid.manifest import checksum, ordinary_path
from .reader import read_json, reject_constant, unique_object

MAX_BYTES = 512 * 1024
TOKEN = re.compile(
    r"[MmLlHhVvCcSsQqTtAaZz]|[+-]?(?:[0-9]+(?:\.[0-9]*)?|\.[0-9]+)(?:[Ee][+-]?[0-9]+)?"
)
ARITY = dict(M=2, L=2, H=1, V=1, C=6, S=4, Q=4, T=2, A=7, Z=0)


def valid_path(path):
    if not isinstance(path, str) or len(path) > 32768:
        return False
    tokens = []
    end = 0
    for match in TOKEN.finditer(path):
        gap = path[end : match.start()]
        token = match.group()
        if not re.fullmatch(r"[ \t\r\n]*(?:,[ \t\r\n]*)?", gap):
            return False
        if "," in gap and (not tokens or tokens[-1].isalpha() or token.isalpha()):
            return False
        tokens.append(token)
        end = match.end()
    if not re.fullmatch(r"[ \t\r\n]*", path[end:]) or not tokens:
        return False
    if tokens[0] not in ("M", "m"):
        return False
    i = 0
    drawn = False
    while i < len(tokens):
        command = tokens[i].upper()
        if command not in ARITY:
            return False
        i += 1
        start = i
        while i < len(tokens) and not tokens[i].isalpha():
            i += 1
        values = tokens[start:i]
        arity = ARITY[command]
        if arity == 0:
            if values:
                return False
            continue
        if not values or len(values) % arity:
            return False
        for j, token in enumerate(values):
            value = float(token)
            if not math.isfinite(value) or abs(value) > 10000:
                return False
            if command == "A":
                field = j % 7
                if field in (0, 1) and value < 0:
                    return False
                if field in (3, 4) and token not in ("0", "1"):
                    return False
        drawn |= command != "M" or len(values) > 2
    return drawn


def stroke_count(raw):
    if not 0 < len(raw) <= MAX_BYTES:
        raise PipelineError("Stroke exceeds byte bounds")
    try:
        data = json.loads(
            raw.decode("utf-8"),
            object_pairs_hook=unique_object,
            parse_constant=reject_constant,
        )
        if not isinstance(data, dict) or set(data) - {
            "strokes",
            "medians",
            "radStrokes",
        }:
            raise ValueError
        strokes = data["strokes"]
        medians = data["medians"]
        if (
            not isinstance(strokes, list)
            or not isinstance(medians, list)
            or not 1 <= len(strokes) <= 64
            or len(strokes) != len(medians)
            or not all(valid_path(path) for path in strokes)
        ):
            raise ValueError
        radicals = data.get("radStrokes", [])
        if (
            not isinstance(radicals, list)
            or any(type(n) is not int or not 0 <= n < len(strokes) for n in radicals)
            or len(set(radicals)) != len(radicals)
        ):
            raise ValueError
        for median in medians:
            if not isinstance(median, list) or not 2 <= len(median) <= 4096:
                raise ValueError
            for point in median:
                if (
                    not isinstance(point, list)
                    or len(point) != 2
                    or any(
                        type(n) not in (int, float)
                        or not math.isfinite(n)
                        or abs(n) > 10000
                        for n in point
                    )
                ):
                    raise ValueError
    except (KeyError, TypeError, ValueError, OverflowError, RecursionError):
        raise PipelineError("Invalid Hanzi Writer stroke structure") from None
    return len(strokes)


def checked_bytes(path, evidence, count):
    path = ordinary_path(path)
    with path.open("rb") as stream:
        raw = stream.read(MAX_BYTES + 1)
    if (
        evidence.get("status") != "CANDIDATE"
        or evidence.get("sha256") != checksum(raw)
        or evidence.get("sizeBytes") != len(raw)
        or evidence.get("strokeCount") != count
        or stroke_count(raw) != count
    ):
        raise PipelineError(
            "Stroke bytes do not match approved metadata and source index"
        )
    return raw


def preflight(plan, source_root, permission_path, output):
    root = ordinary_path(source_root, directory=True)
    _, permissions = read_json(ordinary_path(permission_path))
    if (
        not isinstance(permissions, dict)
        or permissions.get("schemaVersion") != "character-stroke-storage-1"
        or permissions.get("planFingerprint") != fingerprint(plan)
        or not isinstance(permissions.get("items"), dict)
        or set(permissions["items"]) != set(plan["items"])
    ):
        raise PipelineError("Storage permissions must match reviewed scope")
    result = {}
    payloads = {}
    for hanzi, decision in sorted(plan["items"].items()):
        evidence = decision["stroke"]
        count = decision["metadata"]["strokeCount"]
        raw = checked_bytes(root / f"{hanzi}.json", evidence, count)
        permission = permissions["items"][hanzi]
        if (
            not isinstance(permission, dict)
            or permission.get("allowStorage") is not True
            or permission.get("sha256") != checksum(raw)
        ):
            raise PipelineError("Explicit storage permission and checksum required")
        version = reviewed_text(plan["strokeVersion"], 100, "sourceVersion")
        reference = reviewed_text(
            permission.get("sourceReference"), 2000, "sourceReference"
        )
        license_ref = reviewed_text(
            permission.get("licenseReference"), 2000, "licenseReference"
        )
        reason = reviewed_text(permission.get("evidence"), 2000, "storage evidence")
        digest = checksum(raw)
        declaration = {
            "format": "HANZI_WRITER_JSON",
            "sizeBytes": len(raw),
            "sha256": digest,
            "sourceType": "EXTERNAL",
            "provider": "HANZI_WRITER_DATA",
            "sourceReference": reference,
            "licenseReference": license_ref,
            "provenance": {
                "hanzi": hanzi,
                "sourceVersion": version,
                "strokeCount": count,
                "storageEvidence": reason,
            },
        }
        result[hanzi] = {"file": f"strokes/{digest}.json", "declaration": declaration}
        payloads[digest] = raw
    folder = ordinary_path(output, directory=True) / "strokes"
    folder.mkdir(exist_ok=False)
    for digest, raw in payloads.items():
        with (folder / f"{digest}.json").open("xb") as stream:
            stream.write(raw)
    return {
        "schemaVersion": "character-stroke-manifest-1",
        "planFingerprint": fingerprint(plan),
        "items": result,
    }


def load_manifest(plan, manifest_path, permission_path):
    path = ordinary_path(manifest_path)
    _, manifest = read_json(path)
    if (
        not isinstance(manifest, dict)
        or manifest.get("schemaVersion") != "character-stroke-manifest-1"
        or manifest.get("planFingerprint") != fingerprint(plan)
        or not isinstance(manifest.get("items"), dict)
        or set(manifest["items"]) != set(plan["items"])
    ):
        raise PipelineError("Stroke manifest does not match reviewed plan")
    _, permissions = read_json(ordinary_path(permission_path))
    if (
        not isinstance(permissions, dict)
        or permissions.get("schemaVersion") != "character-stroke-storage-1"
        or permissions.get("planFingerprint") != fingerprint(plan)
        or not isinstance(permissions.get("items"), dict)
        or set(permissions["items"]) != set(plan["items"])
    ):
        raise PipelineError("Storage permission scope changed")
    for hanzi, row in manifest["items"].items():
        if (
            not isinstance(row, dict)
            or set(row) != {"file", "declaration"}
            or not isinstance(row.get("declaration"), dict)
        ):
            raise PipelineError("Invalid stroke manifest row")
        declaration = row["declaration"]
        if set(declaration) != {
            "format",
            "sizeBytes",
            "sha256",
            "sourceType",
            "provider",
            "sourceReference",
            "licenseReference",
            "provenance",
        }:
            raise PipelineError("Invalid stroke declaration fields")
        digest = declaration.get("sha256")
        evidence = plan["items"][hanzi]["stroke"]
        count = plan["items"][hanzi]["metadata"]["strokeCount"]
        provenance = declaration.get("provenance")
        if (
            digest != evidence.get("sha256")
            or row.get("file") != f"strokes/{digest}.json"
            or declaration.get("format") != "HANZI_WRITER_JSON"
            or declaration.get("sizeBytes") != evidence.get("sizeBytes")
            or not isinstance(provenance, dict)
            or set(provenance)
            != {"hanzi", "sourceVersion", "strokeCount", "storageEvidence"}
            or provenance.get("hanzi") != hanzi
            or provenance.get("sourceVersion") != plan["strokeVersion"]
            or not positive(provenance.get("strokeCount"))
            or provenance["strokeCount"] != count
        ):
            raise PipelineError("Invalid stroke manifest item")
        permission = permissions["items"][hanzi]
        if (
            not isinstance(permission, dict)
            or permission.get("allowStorage") is not True
            or permission.get("sha256") != digest
            or declaration.get("sourceType") != "EXTERNAL"
            or declaration.get("provider") != "HANZI_WRITER_DATA"
            or declaration.get("sourceReference")
            != reviewed_text(permission.get("sourceReference"), 2000, "sourceReference")
            or declaration.get("licenseReference")
            != reviewed_text(
                permission.get("licenseReference"), 2000, "licenseReference"
            )
            or provenance.get("storageEvidence")
            != reviewed_text(permission.get("evidence"), 2000, "storage evidence")
        ):
            raise PipelineError("Stroke declaration does not match storage permission")
        checked_bytes(path.parent / row["file"], evidence, count)
    return manifest
