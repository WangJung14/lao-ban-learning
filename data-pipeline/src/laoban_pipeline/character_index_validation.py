"""Validate a persisted source index before using candidate evidence."""

import re

from .dataset import PipelineError


def require(condition: bool, message: str) -> None:
    if not condition:
        raise PipelineError(f"Invalid character source index: {message}")


def text(value) -> bool:
    return isinstance(value, str) and bool(value.strip())


def digest(value) -> bool:
    return isinstance(value, str) and bool(re.fullmatch(r"[0-9a-f]{64}", value))


def strings(value) -> bool:
    return isinstance(value, list) and all(text(item) for item in value)


def source(value, with_digest: bool = True) -> None:
    require(isinstance(value, dict), "source descriptor")
    require(text(value.get("version")), "source version")
    if with_digest:
        require(digest(value.get("sha256")), "source digest")


def validate_sources(sources) -> None:
    require(isinstance(sources, dict), "sources")
    source(sources.get("dictionary"))
    unihan = sources.get("unihan")
    source(unihan, with_digest=False)
    files = unihan.get("files")
    require(isinstance(files, list) and bool(files), "Unihan files")
    for item in files:
        require(
            isinstance(item, dict)
            and text(item.get("file"))
            and digest(item.get("sha256")),
            "Unihan file evidence",
        )
    source(sources.get("strokes"), with_digest=False)
    vi = sources.get("vietnamese")
    if vi is not None:
        source(vi)
        require(text(vi.get("reference")), "Vietnamese reference")


def validate_entry(entry, has_vi: bool) -> None:
    require(isinstance(entry, dict), "entry")
    require(
        set(entry) == {"dictionary", "unihan", "stroke", "vietnamese"},
        "entry fields",
    )
    dictionary = entry["dictionary"]
    if dictionary is not None:
        require(isinstance(dictionary, dict), "dictionary entry")
        require(strings(dictionary.get("pinyin")), "dictionary pinyin")
        require(isinstance(dictionary.get("radical"), str), "dictionary radical")
        require(isinstance(dictionary.get("definitionEn"), str), "definition")
    unihan = entry["unihan"]
    require(isinstance(unihan, dict), "Unihan entry")
    require(all(strings(values) for values in unihan.values()), "Unihan values")
    stroke = entry["stroke"]
    require(isinstance(stroke, dict), "stroke evidence")
    status = stroke.get("status")
    require(status in ("MISSING", "INVALID", "CANDIDATE"), "stroke status")
    if status == "CANDIDATE":
        require(digest(stroke.get("sha256")), "stroke digest")
        size = stroke.get("sizeBytes")
        count = stroke.get("strokeCount")
        require(type(size) is int and 1 <= size <= 524288, "stroke size")
        require(type(count) is int and 1 <= count <= 64, "stroke count")
    vi = entry["vietnamese"]
    if vi is not None:
        require(has_vi, "Vietnamese provenance missing")
        require(isinstance(vi, dict), "Vietnamese entry")
        gloss = vi.get("meaningVi")
        require(gloss is None or isinstance(gloss, str), "Vietnamese gloss")
        rows = vi.get("readings", [])
        require(isinstance(rows, list), "Vietnamese readings")
        for row in rows:
            require(
                isinstance(row, dict)
                and text(row.get("pinyin"))
                and text(row.get("meaningVi")),
                "Vietnamese reading gloss",
            )
