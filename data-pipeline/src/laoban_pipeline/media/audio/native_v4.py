"""V4: targeted Kaikki/Commons and optional local native recording packs."""

import argparse
import gzip
import hashlib
import json
import re
import shutil
import subprocess
import sys
import tempfile
import unicodedata
from collections import Counter
from pathlib import Path
from urllib.parse import quote

import httpx

from . import native_v3 as v3
from .native_v2 import MAX_BYTES, atomic_json, digest, pinyin_key, validate_mp3

BASE_SCHEMA = "native-audio-merged-1"
SCHEMA = "native-audio-4-supplement"
EXTENSIONS = {".wav", ".ogg", ".oga", ".flac", ".mp3"}
HANZI = re.compile(r"[\u3400-\u9fff]+")
SOURCE_PAGES = {
    "SHTOOKA": "https://fsi-languages.yojik.eu/audiocollections/audiocollections.html",
    "SINODEX": "https://sinodex.org/",
}


def word_key(text):
    return unicodedata.normalize("NFC", text.strip())


def base_items(base):
    data = v3.read(base)
    if data.get("schemaVersion") != BASE_SCHEMA:
        raise ValueError("Expected V1–V3 merged manifest")
    rows = data["items"]
    ids = [str(row["request"]["id"]) for row in rows]
    if len(set(ids)) != len(ids):
        raise ValueError("Duplicate vocabulary IDs")
    if any(
        row["downloadStatus"] not in {"DOWNLOADED", "MISSING", "FAILED"} for row in rows
    ):
        raise ValueError("Unknown base download status")
    return rows


def requests_by_form(rows, aliases):
    result = {}
    for row in rows:
        if row["downloadStatus"] == "DOWNLOADED":
            continue
        req = row["request"]
        word = word_key(req["hanzi"])
        for form in {word, *aliases.get(word, [])}:
            if HANZI.fullmatch(form):
                result.setdefault(form, []).append(req)
    return result


def filename_ok(name):
    return (
        isinstance(name, str)
        and 1 <= len(name) <= 240
        and Path(name).suffix.lower() in EXTENSIONS
        and not any(ch in name for ch in "/\\|#[]{}")
        and not any(ord(ch) < 32 for ch in name)
        and not name.startswith(".")
    )


def entry_forms(entry):
    word = entry.get("word")
    if not isinstance(word, str):
        return set()
    forms = {word_key(word)}
    for form in entry.get("forms", []):
        if isinstance(form.get("form"), str) and set(form.get("tags", [])) & {
            "Simplified-Chinese",
            "Traditional-Chinese",
        }:
            forms.add(word_key(form["form"]))
    return forms


def add_hit(hits, request, candidate):
    ident = str(request["id"])
    identity = candidate.get("title") or candidate["relativePath"]
    key = (candidate["provider"], identity)
    hits.setdefault(ident, {}).setdefault(key, candidate)


def scan_kaikki(source, wanted, hits):
    opener = gzip.open if source.suffix == ".gz" else open
    with opener(source, "rt", encoding="utf-8-sig") as stream:
        for line in stream:
            if not line.strip():
                continue
            entry = json.loads(line)
            if entry.get("lang_code") not in {"zh", "cmn"}:
                continue
            forms = entry_forms(entry)
            relevant = forms & wanted.keys()
            if not relevant:
                continue
            sounds = entry.get("sounds", [])
            readings = {
                pinyin_key(s["zh_pron"])
                for s in sounds
                if "Mandarin" in s.get("tags", [])
                and "Pinyin" in s.get("tags", [])
                and isinstance(s.get("zh_pron"), str)
            }
            for sound in sounds:
                tags = set(sound.get("tags", []))
                name = sound.get("audio")
                # No Standard-tag or mp3_url requirement; retain explicit
                # Mandarin evidence and use the original Commons recording.
                if "Mandarin" not in tags or not filename_ok(name):
                    continue
                if tags & {
                    "Cantonese",
                    "Hakka",
                    "Min-Nan",
                    "Wu",
                    "Gan",
                    "Jin",
                    "Xiang",
                }:
                    continue
                for form in relevant:
                    for req in wanted[form]:
                        expected = pinyin_key(req["pinyin"])
                        if readings and expected not in readings:
                            # Numeric vs diacritic conventions may differ.
                            # Conservative: leave for another source.
                            continue
                        add_hit(
                            hits,
                            req,
                            {
                                "provider": "KAIKKI_COMMONS",
                                "title": "File:" + name.replace("_", " "),
                                "speaker": "",
                                "matchType": "HANZI_MANDARIN_METADATA",
                                "sourceReadings": sorted(readings),
                                "sourceTags": sorted(tags),
                                "source": "https://en.wiktionary.org/wiki/"
                                + quote(entry["word"]),
                            },
                        )


def title_probes(wanted):
    """Exact Hanzi titles only; no fuzzy pinyin or arbitrary search hits."""
    result = {}
    for form, reqs in wanted.items():
        for prefix in ("Zh-", "Mandarin Chinese pronunciation-m-"):
            for ext in (".ogg", ".wav", ".mp3", ".flac"):
                title = f"File:{prefix}{form}{ext}"
                result[title] = reqs
    return result


def probe_commons(http, wanted, hits):
    probes = title_probes(wanted)
    titles = sorted(probes)
    for start in range(0, len(titles), 40):
        batch = titles[start : start + 40]
        data = v3.request_json(
            http,
            {
                "action": "query",
                "titles": "|".join(batch),
                "prop": "imageinfo",
                "iiprop": "mime|size",
            },
        )
        for page in data["query"]["pages"]:
            title = page.get("title", "").replace("_", " ")
            info = page.get("imageinfo", [])
            if title not in probes or not info:
                continue
            if not str(info[0].get("mime", "")).startswith(
                ("audio/", "application/ogg")
            ):
                continue
            for req in probes[title]:
                add_hit(
                    hits,
                    req,
                    {
                        "provider": "COMMONS_EXACT_TITLE",
                        "title": title,
                        "speaker": "",
                        "matchType": "HANZI_TITLE_UNVERIFIED",
                        "source": "https://commons.wikimedia.org/wiki/"
                        + quote(title.replace(" ", "_")),
                    },
                )


def pack_tags(path):
    proc = subprocess.run(
        [
            "ffprobe",
            "-v",
            "error",
            "-show_entries",
            "format_tags:stream_tags",
            "-of",
            "json",
            str(path),
        ],
        capture_output=True,
        text=True,
        timeout=15,
        check=True,
    )
    data = json.loads(proc.stdout)
    tags = dict(data.get("format", {}).get("tags", {}))
    for stream in data.get("streams", []):
        tags.update(stream.get("tags", {}))
    return {str(k).upper(): str(v) for k, v in tags.items()}


def scan_pack(root, kind, wanted, hits):
    root = root.resolve()
    if not root.is_dir():
        raise ValueError("Pack must be an extracted local directory")
    for path in sorted(root.rglob("*")):
        if (
            not path.is_file()
            or path.is_symlink()
            or path.suffix.lower() not in EXTENSIONS
        ):
            continue
        if not path.resolve().is_relative_to(root) or path.stat().st_size > MAX_BYTES:
            continue
        try:
            tags = pack_tags(path)
        except (ValueError, OSError, subprocess.SubprocessError):
            continue
        if kind == "SHTOOKA":
            lang = tags.get("SWAC_LANG", "").lower()
            if lang not in {"cmn", "chi", "zho", "zh", "zh-cn"}:
                continue
            word = word_key(tags.get("SWAC_TEXT", ""))
        else:
            # Personal-use pack: only complete Hanzi filename or title.
            # Do not extract arbitrary Chinese substrings from filenames.
            word = word_key(tags.get("TITLE", ""))
            if not HANZI.fullmatch(word):
                word = word_key(path.stem)
        for req in wanted.get(word, []):
            add_hit(
                hits,
                req,
                {
                    "provider": kind,
                    "relativePath": path.relative_to(root).as_posix(),
                    "originalSha256": digest(path),
                    "speaker": tags.get("SWAC_SPEAKER_NAME", tags.get("ARTIST", "")),
                    "license": tags.get("SWAC_LICENSE", tags.get("LICENSE", "")),
                    "matchType": "LOCAL_HANZI_METADATA",
                    "source": SOURCE_PAGES[kind],
                    "rightsStatus": "PENDING_REVIEW",
                },
            )


def protect(base, output, source=None, pack=None):
    v3.protect(output, [base])
    if source and source.resolve().is_relative_to(output.resolve()):
        raise ValueError("Keep Kaikki input outside output")
    if pack:
        p, o = pack.resolve(), output.resolve()
        if p.is_relative_to(o) or o.is_relative_to(p):
            raise ValueError("Pack and output directories must be separate")


def discover(http, args):
    protect(args.base, args.output, args.kaikki, args.pack)
    rows = base_items(args.base)
    wanted = requests_by_form(rows, v3.load_aliases(args.aliases))
    hits = {}
    if args.kaikki:
        scan_kaikki(args.kaikki, wanted, hits)
    if http is not None:
        probe_commons(http, wanted, hits)
    if args.pack:
        scan_pack(args.pack, args.pack_kind, wanted, hits)
    items = [
        {
            "request": row["request"],
            "candidates": list(hits.get(str(row["request"]["id"]), {}).values()),
        }
        for row in rows
        if row["downloadStatus"] != "DOWNLOADED"
    ]
    coverage = Counter()
    for item in items:
        coverage.update({c["provider"] for c in item["candidates"]})
    matched = sum(bool(i["candidates"]) for i in items)
    result = {
        "schemaVersion": "native-match-4-supplement",
        "baseSha256": digest(args.base),
        "items": items,
        "coverageBySource": dict(coverage),
        "matched": matched,
        "missing": len(items) - matched,
        "publicationApproved": False,
    }
    args.output.mkdir(parents=True, exist_ok=True)
    atomic_json(args.output / "matches.json", result)
    atomic_json(
        args.output / "missing.json",
        [i["request"] for i in items if not i["candidates"]],
    )
    print(f"Matched: {matched}; missing: {len(items) - matched}")
    print("Coverage by source (may overlap):", dict(coverage))
    return result


def commons_info(http, candidate):
    title = candidate["title"]
    data = v3.request_json(
        http,
        {
            "action": "query",
            "titles": title,
            "prop": "imageinfo",
            "iiprop": "url|size|mime|sha1|extmetadata",
        },
    )
    page = data["query"]["pages"][0]
    actual = page["title"].replace("_", " ")
    if actual != title.replace("_", " ") or not actual.startswith("File:"):
        raise ValueError("Commons title differs")
    filename = actual[5:].replace(" ", "_")
    if not filename_ok(filename):
        raise ValueError("Invalid Commons filename")
    info = page["imageinfo"][0]
    if not str(info["mime"]).startswith(("audio/", "application/ogg")):
        raise ValueError("Not an audio file")
    size = info["size"]
    if not 0 < size <= MAX_BYTES:
        raise ValueError("Recording exceeds size limit")
    bucket = hashlib.md5(filename.encode(), usedforsecurity=False).hexdigest()
    url = (
        f"https://upload.wikimedia.org/wikipedia/commons/{bucket[0]}/{bucket[:2]}/"
        + quote(filename, safe="")
    )
    ext = info.get("extmetadata", {})
    meta = {
        k: ext.get(k, {}).get("value")
        for k in ("Artist", "Credit", "LicenseShortName", "LicenseUrl")
    }
    if not meta["LicenseShortName"] or not meta["LicenseUrl"]:
        raise ValueError("Missing license metadata")
    return (
        url,
        size,
        info["sha1"],
        {
            **meta,
            "originalUrl": url,
            "originalSha1": info["sha1"],
            "descriptionUrl": info.get("descriptionurl"),
        },
    )


def get_original(http, candidate, args, pending):
    if candidate["provider"] in SOURCE_PAGES:
        if not args.pack or args.pack_kind != candidate["provider"]:
            raise ValueError("Local pack required")
        root = args.pack.resolve()
        path = (root / candidate["relativePath"]).resolve()
        if (
            not path.is_relative_to(root)
            or not path.is_file()
            or path.stat().st_size > MAX_BYTES
        ):
            raise ValueError("Invalid local recording")
        shutil.copyfile(path, pending)
        if digest(pending) != candidate["originalSha256"]:
            raise ValueError("Local recording checksum differs")
        return {
            "Artist": candidate["speaker"],
            "LicenseShortName": candidate["license"],
            "source": candidate["source"],
            "rightsStatus": "PENDING_REVIEW",
            "originalSha256": candidate["originalSha256"],
        }
    url, size, sha, meta = commons_info(http, candidate)
    with http.stream("GET", url) as response, pending.open("wb") as stream:
        response.raise_for_status()
        received = 0
        for chunk in response.iter_bytes():
            received += len(chunk)
            if received > MAX_BYTES:
                raise ValueError("Recording exceeds limit")
            stream.write(chunk)
    if received != size or not v3.sha1_matches(pending, sha):
        raise ValueError("Original recording checksum differs")
    return meta


def clip(http, candidate, args):
    folder = args.output / "clips"
    folder.mkdir(exist_ok=True)
    identity = hashlib.sha256(
        json.dumps(candidate, ensure_ascii=False, sort_keys=True).encode()
    ).hexdigest()
    target = folder / (identity + ".mp3")
    sidecar = folder / (identity + ".json")
    if target.is_file() and sidecar.is_file():
        data = v3.read(sidecar)
        if data["sha256"] == digest(target):
            return target, data["sha256"], validate_mp3(target), data["metadata"]
    with tempfile.TemporaryDirectory(dir=folder) as temp:
        original = Path(temp) / "original"
        pending = Path(temp) / "clip.mp3"
        meta = get_original(http, candidate, args, original)
        subprocess.run(
            [
                "ffmpeg",
                "-v",
                "error",
                "-xerror",
                "-i",
                str(original),
                "-map",
                "0:a:0",
                "-vn",
                "-ac",
                "1",
                "-ar",
                "24000",
                "-c:a",
                "libmp3lame",
                "-b:a",
                "64k",
                str(pending),
            ],
            capture_output=True,
            timeout=60,
            check=True,
        )
        duration = validate_mp3(pending)
        sha = digest(pending)
        pending.replace(target)
    atomic_json(sidecar, {"sha256": sha, "metadata": meta})
    return target, sha, duration, meta


def download(http, args):
    # Re-discover from trusted inputs rather than trust editable candidate URLs.
    data = discover(None if args.no_commons else http, args)
    items = []
    for entry in data["items"]:
        row = {**entry, "qualityStatus": "PENDING_REVIEW", "downloadStatus": "MISSING"}
        for candidate in entry["candidates"]:
            try:
                target, sha, duration, meta = clip(http, candidate, args)
            except (
                httpx.HTTPError,
                OSError,
                ValueError,
                KeyError,
                IndexError,
                subprocess.SubprocessError,
            ) as exc:
                error = v3.describe_failure(exc)
                row.update(downloadStatus="FAILED", error=error)
                row.setdefault("attemptErrors", []).append(
                    {
                        "candidate": candidate,
                        "error": error,
                    }
                )
                print(f"{entry['request']['id']}: {error}", flush=True)
                continue
            row.update(
                downloadStatus="DOWNLOADED",
                selected=candidate,
                file=f"clips/{target.name}",
                sha256=sha,
                metrics={"duration_seconds": duration},
                sourceMetadata=meta,
            )
            row.pop("error", None)
            break
        items.append(row)
        print(f"{entry['request']['id']}: {row['downloadStatus']}", flush=True)
    result = {**data, "schemaVersion": SCHEMA, "items": items}
    v3.summarize(args.output, result)
    return int(bool(result["failed"]))


def merge(base, supplement, output, *, schema=SCHEMA, pipeline_version=4):
    v3.protect(output, [base, supplement])
    originals = base_items(base)
    extra = v3.read(supplement)
    if extra.get("schemaVersion") != schema or extra.get("baseSha256") != digest(base):
        raise ValueError("Supplement belongs to a different base")
    known = {str(row["request"]["id"]): row for row in originals}
    additions = {}
    for row in extra["items"]:
        ident = str(row["request"]["id"])
        if (
            ident in additions
            or ident not in known
            or known[ident]["request"] != row["request"]
            or known[ident]["downloadStatus"] == "DOWNLOADED"
            or row["downloadStatus"] not in {"DOWNLOADED", "MISSING", "FAILED"}
        ):
            raise ValueError("Invalid supplement row")
        additions[ident] = row
    output.mkdir(parents=True, exist_ok=True)
    folder = output / "clips"
    folder.mkdir(exist_ok=True)
    items = []
    for original in originals:
        replacement = additions.get(str(original["request"]["id"]))
        row = dict(replacement if replacement is not None else original)
        parent = supplement.parent if replacement is not None else base.parent
        if replacement is not None:
            row["pipelineVersion"] = pipeline_version
        if row["downloadStatus"] == "DOWNLOADED":
            name, sha = row["file"], row["sha256"]
            if not re.fullmatch(r"clips/[a-f0-9]{40,64}\.mp3", name):
                raise ValueError("Invalid clip path")
            src = parent / name
            if not re.fullmatch(r"[a-f0-9]{64}", sha) or digest(src) != sha:
                raise ValueError("Clip checksum differs")
            dst = folder / (sha + ".mp3")
            if not dst.is_file() or digest(dst) != sha:
                with tempfile.TemporaryDirectory(dir=folder) as temp:
                    pending = Path(temp) / "clip.mp3"
                    shutil.copyfile(src, pending)
                    if digest(pending) != sha:
                        raise ValueError("Copied clip checksum differs")
                    pending.replace(dst)
            row["file"] = f"clips/{dst.name}"
        items.append(row)
    v3.summarize(
        output,
        {
            "schemaVersion": BASE_SCHEMA,
            "inputs": [digest(base), digest(supplement)],
            "publicationApproved": False,
            "items": items,
        },
    )


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="action", required=True)
    for name in ("match", "download"):
        cmd = commands.add_parser(name)
        cmd.add_argument("--base", type=Path, required=True)
        cmd.add_argument("--output", type=Path, required=True)
        cmd.add_argument("--kaikki", type=Path)
        cmd.add_argument("--aliases", type=Path)
        cmd.add_argument("--pack", type=Path)
        cmd.add_argument("--pack-kind", choices=sorted(SOURCE_PAGES))
        cmd.add_argument("--no-commons", action="store_true")
        cmd.add_argument("--contact", required=True)
    cmd = commands.add_parser("merge")
    cmd.add_argument("--base", type=Path, required=True)
    cmd.add_argument("--v4", type=Path, required=True)
    cmd.add_argument("--output", type=Path, required=True)
    args = parser.parse_args(argv)
    try:
        if args.action == "merge":
            merge(args.base, args.v4, args.output)
        else:
            if bool(args.pack) != bool(args.pack_kind):
                raise ValueError("Use --pack and --pack-kind together")
            if args.no_commons and not args.kaikki and not args.pack:
                raise ValueError("No source selected")
            with httpx.Client(
                timeout=30,
                follow_redirects=False,
                headers={"User-Agent": f"LaoBanNativeV4/0.1 ({args.contact})"},
            ) as http:
                if args.action == "match":
                    discover(None if args.no_commons else http, args)
                else:
                    return download(http, args)
        return 0
    except (
        ValueError,
        OSError,
        KeyError,
        TypeError,
        IndexError,
        httpx.HTTPError,
        subprocess.SubprocessError,
    ) as exc:
        print(f"Error: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
