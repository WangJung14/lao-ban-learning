"""V3: discover Lingua Libre audio, download missing words, merge local results."""

import argparse
import gzip
import hashlib
import html
import json
import re
import shutil
import subprocess
import sys
import tempfile
import time
import unicodedata
from pathlib import Path
from urllib.parse import quote, unquote, urlsplit

import httpx

from .native_v2 import API, MAX_BYTES, atomic_json, digest, validate_mp3

CATEGORY = "Category:Lingua Libre pronunciation-cmn"
TITLE = re.compile(r"File:LL-Q\d+ \(cmn\)-(.+)-([^-]+)\.(wav|ogg|oga|flac|mp3)$", re.I)
SCHEMAS = ("native-audio-1", "native-audio-2-supplement", "native-audio-3-supplement")


def read(path):
    return json.loads(path.read_text(encoding="utf-8-sig"))


def key(text):
    return unicodedata.normalize("NFC", text.strip())


def parse_title(title):
    match = TITLE.fullmatch(title.replace("_", " "))
    if not match:
        return None
    speaker, word, _ = match.groups()
    return {"title": title, "speaker": speaker, "word": key(word)}


def request_json(http, params):
    for attempt in range(3):
        response = http.get(
            API, params={"format": "json", "formatversion": 2, "maxlag": 5, **params}
        )
        if response.status_code in {429, 502, 503, 504}:
            delay = response.headers.get("Retry-After", "")
            if attempt < 2 and (not delay.isdigit() or int(delay) <= 60):
                time.sleep(int(delay) if delay.isdigit() else 2 ** (attempt + 1))
                continue
        response.raise_for_status()
        data = response.json()
        if "error" in data:
            if data["error"].get("code") == "maxlag" and attempt < 2:
                time.sleep(5)
                continue
            raise ValueError(str(data["error"]))
        return data
    raise ValueError("Commons API unavailable")


def index(http, output):
    records = {}
    continuation = {}
    seen = set()
    while True:
        data = request_json(
            http,
            {
                "action": "query",
                "list": "categorymembers",
                "cmtitle": CATEGORY,
                "cmtype": "file",
                "cmlimit": 500,
                **continuation,
            },
        )
        for row in data["query"]["categorymembers"]:
            parsed = parse_title(row["title"])
            if parsed:
                records[row["title"]] = parsed
        continuation = data.get("continue")
        if not continuation:
            break
        token = json.dumps(continuation, sort_keys=True)
        if token in seen:
            raise ValueError("Repeated API continuation")
        seen.add(token)
        time.sleep(0.25)
    if not records:
        raise ValueError("Empty Lingua Libre catalog")
    output.parent.mkdir(parents=True, exist_ok=True)
    atomic_json(
        output,
        {
            "schemaVersion": "lingua-libre-index-1",
            "category": CATEGORY,
            "items": sorted(records.values(), key=lambda r: r["title"]),
        },
    )
    print(f"Indexed {len(records)} recordings")


def load_manifests(paths):
    combined = {}
    for i, path in enumerate(paths):
        data = read(path)
        if data.get("schemaVersion") != SCHEMAS[i]:
            raise ValueError(f"Unexpected manifest schema: {path}")
        if i and data.get("v1Sha256") != digest(paths[0]):
            raise ValueError("Supplement was built from a different V1 manifest")
        seen = set()
        for row in data["items"]:
            req = row["request"]
            ident = str(req["id"])
            if ident in seen:
                raise ValueError(f"Duplicate vocabulary ID: {ident}")
            seen.add(ident)
            status = row["downloadStatus"]
            if status not in {"DOWNLOADED", "MISSING", "FAILED"}:
                raise ValueError(f"Unknown status: {status}")
            if i:
                if ident not in combined or combined[ident][0]["request"] != req:
                    raise ValueError(f"Supplement request differs: {ident}")
                if combined[ident][0]["downloadStatus"] == "DOWNLOADED":
                    continue
            combined[ident] = (row, path.parent, i + 1)
    return combined


def protect(output, paths):
    root = output.resolve()
    for path in paths:
        parent = path.resolve().parent
        if root == parent or parent in root.parents or root in parent.parents:
            raise ValueError("Use an independent output directory")


def match(paths, catalog, output, aliases=None):
    protect(output, paths)
    if (
        output.resolve() == catalog.resolve()
        or catalog.resolve().parent == output.resolve()
    ):
        raise ValueError("Keep catalog outside output")
    original = load_manifests(paths)
    data = read(catalog)
    if data.get("schemaVersion") != "lingua-libre-index-1":
        raise ValueError("Invalid V3 catalog")
    by_word = {}
    for row in data["items"]:
        parsed = parse_title(row["title"])
        if parsed:
            by_word.setdefault(parsed["word"], []).append(parsed)
    items = []
    for row, _, _ in original.values():
        if row["downloadStatus"] == "DOWNLOADED":
            continue
        req = row["request"]
        word = key(req["hanzi"])
        forms = [word]
        if aliases:
            forms += sorted(set(aliases.get(word, [])) - {word})
        hits = {}
        for form in forms:
            for candidate in by_word.get(key(form), []):
                hits.setdefault(
                    candidate["title"],
                    {
                        **candidate,
                        "provider": "LINGUA_LIBRE",
                        "matchType": "HANZI_ONLY"
                        if form == word
                        else "ALIAS_HANZI_ONLY",
                        "source": "https://commons.wikimedia.org/wiki/"
                        + quote(candidate["title"].replace(" ", "_")),
                    },
                )
        items.append({"request": req, "candidates": list(hits.values())})
    result = {
        "schemaVersion": "native-match-3-supplement",
        "v1Sha256": digest(paths[0]),
        "v2Sha256": digest(paths[1]),
        "catalogSha256": digest(catalog),
        "items": items,
        "publicationApproved": False,
    }
    output.mkdir(parents=True, exist_ok=True)
    atomic_json(output / "matches.json", result)
    atomic_json(
        output / "missing.json", [i["request"] for i in items if not i["candidates"]]
    )
    count = sum(bool(i["candidates"]) for i in items)
    print(f"Matched: {count}; missing: {len(items) - count}")
    return result


def commons_original_url(title, reported_url):
    """Resolve only the verified file title on the fixed Commons upload host.

    Commons uses the first two MD5 characters of the UTF-8 filename for
    original-file directories. Never follow an unexpected API-supplied host.
    """
    if not isinstance(title, str) or not parse_title(title):
        raise ValueError("Invalid Lingua Libre file title")
    filename = title.removeprefix("File:").replace(" ", "_")
    if any(ch in filename for ch in "/\\") or any(ord(ch) < 32 for ch in filename):
        raise ValueError("Invalid Commons filename")
    bucket = hashlib.md5(filename.encode("utf-8"), usedforsecurity=False).hexdigest()
    path = f"/wikipedia/commons/{bucket[0]}/{bucket[:2]}/{quote(filename, safe='')}"
    canonical = "https://upload.wikimedia.org" + path
    if isinstance(reported_url, str):
        try:
            parsed = urlsplit(reported_url)
            if (
                parsed.scheme in ("https", "http", "")
                and parsed.netloc.lower() == "upload.wikimedia.org"
                and unquote(parsed.path) == unquote(path)
            ):
                return canonical, False
        except ValueError:
            pass
    # Use only the documented fixed-host path, never the rejected URL.
    # Size and original SHA1 are still checked before conversion.
    return canonical, True


def audio_info(http, candidate):
    data = request_json(
        http,
        {
            "action": "query",
            "titles": candidate["title"],
            "prop": "imageinfo",
            "iiprop": "url|size|mime|sha1|extmetadata",
        },
    )
    page = data["query"]["pages"][0]
    if page.get("title", "").replace("_", " ") != candidate["title"].replace("_", " "):
        raise ValueError("Commons file identity differs")
    info = page["imageinfo"][0]
    url, rebuilt = commons_original_url(page["title"], info.get("url"))
    if rebuilt:
        print(
            f"Rebuilt Commons original URL for {page['title']} "
            f"(API URL: {info.get('url')!r})",
            flush=True,
        )
    if not str(info["mime"]).startswith(("audio/", "application/ogg")):
        raise ValueError("Not audio")
    if not 0 < info["size"] <= MAX_BYTES:
        raise ValueError("Unexpected file size")
    ext = info.get("extmetadata", {})
    meta = {
        name: ext.get(name, {}).get("value")
        for name in ("Artist", "Credit", "LicenseShortName", "LicenseUrl")
    }
    if not meta["LicenseShortName"] or not meta["LicenseUrl"]:
        raise ValueError("Missing license metadata")
    return (
        url,
        info["size"],
        info["sha1"],
        {
            **meta,
            "descriptionUrl": info.get("descriptionurl"),
            "originalSha1": info["sha1"],
            "speaker": candidate["speaker"],
            "originalUrl": url,
            "urlReconstructed": rebuilt,
        },
    )


def sha1_matches(path, expected):
    with path.open("rb") as stream:
        actual = hashlib.file_digest(stream, "sha1").hexdigest()
    # MediaWiki may represent the SHA1 in base 36.
    try:
        return actual == expected.lower() or int(actual, 16) == int(expected, 36)
    except ValueError:
        return False


def clip(http, candidate, output):
    url, size, original_sha, meta = audio_info(http, candidate)
    identity = hashlib.sha256((url + "|" + original_sha).encode()).hexdigest()
    folder = output / "clips"
    folder.mkdir(exist_ok=True)
    dest = folder / f"{identity}.mp3"
    sidecar = folder / f"{identity}.json"
    if dest.is_file() and sidecar.is_file():
        saved = read(sidecar)
        if saved.get("sha256") == digest(dest) and saved.get("metadata") == meta:
            return dest, saved["sha256"], validate_mp3(dest), meta
    with tempfile.TemporaryDirectory(dir=folder) as tmp:
        source = Path(tmp) / "original"
        pending = Path(tmp) / "clip.mp3"
        with http.stream("GET", url) as response, source.open("wb") as stream:
            response.raise_for_status()
            received = 0
            for chunk in response.iter_bytes():
                received += len(chunk)
                if received > MAX_BYTES:
                    raise ValueError("Recording exceeds limit")
                stream.write(chunk)
        if received != size or not sha1_matches(source, original_sha):
            raise ValueError("Original recording checksum differs")
        subprocess.run(
            [
                "ffmpeg",
                "-v",
                "error",
                "-xerror",
                "-i",
                str(source),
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
        checksum = digest(pending)
        pending.replace(dest)
    atomic_json(sidecar, {"sha256": checksum, "metadata": meta})
    return dest, checksum, duration, meta


def review(output, items):
    rows = []
    for row in items:
        req = row["request"]
        selected = row.get("selected", {})
        src = row.get("file", "")
        audio = ""
        if re.fullmatch(r"clips/[a-f0-9]{40,64}\.mp3", src):
            audio = f'<audio controls preload="none" src="{src}"></audio>'
        values = (
            req["hanzi"],
            req["pinyin"],
            row["downloadStatus"],
            selected.get("provider", ""),
            selected.get("speaker", ""),
        )
        cells = "".join(f"<td>{html.escape(str(v))}</td>" for v in values)
        rows.append(f"<tr>{cells}<td>{audio}</td></tr>")
    (output / "review.html").write_text(
        '<!doctype html><html lang="vi"><meta charset="utf-8">'
        "<title>Native audio review</title>"
        "<style>body{font:16px system-ui;margin:24px}td,th{padding:8px}</style>"
        "<h1>Native audio — pending review</h1>"
        "<p>Technical success is not pronunciation or publication approval.</p>"
        "<table><tr><th>Hanzi</th><th>Pinyin</th><th>Status</th>"
        "<th>Source</th><th>Speaker</th><th>Audio</th></tr>"
        + "".join(rows)
        + "</table></html>",
        encoding="utf-8",
    )


def describe_failure(exc):
    """Keep actionable details, including stderr hidden by subprocess.run."""
    detail = str(exc)
    stderr = getattr(exc, "stderr", None)
    if isinstance(stderr, bytes):
        stderr = stderr.decode("utf-8", errors="replace")
    if stderr:
        detail += ": " + stderr.strip()[-2000:]
    return f"{type(exc).__name__}: {detail}"


def download(http, paths, catalog, output, aliases):
    data = match(paths, catalog, output, aliases)
    subprocess.run(["ffmpeg", "-version"], capture_output=True, check=True)
    subprocess.run(["ffprobe", "-version"], capture_output=True, check=True)
    items = []
    for entry in data["items"]:
        record = {
            **entry,
            "qualityStatus": "PENDING_REVIEW",
            "downloadStatus": "MISSING",
        }
        for candidate in entry["candidates"]:
            try:
                target, sha, duration, meta = clip(http, candidate, output)
            except (
                httpx.HTTPError,
                OSError,
                ValueError,
                KeyError,
                IndexError,
                subprocess.SubprocessError,
            ) as exc:
                detail = describe_failure(exc)
                record.update(downloadStatus="FAILED", error=detail)
                record.setdefault("attemptErrors", []).append(
                    {"title": candidate["title"], "error": detail}
                )
                print(
                    f"{entry['request']['id']}: candidate failed: {detail}",
                    flush=True,
                )
                continue
            record.update(
                downloadStatus="DOWNLOADED",
                selected=candidate,
                file=f"clips/{target.name}",
                sha256=sha,
                metrics={"duration_seconds": duration},
                sourceMetadata=meta,
            )
            record.pop("error", None)
            break
        items.append(record)
        print(f"{entry['request']['id']}: {record['downloadStatus']}", flush=True)
    result = {**data, "schemaVersion": SCHEMAS[2], "items": items}
    summarize(output, result)
    return int(bool(result["failed"]))


def summarize(output, result):
    for status in ("DOWNLOADED", "MISSING", "FAILED"):
        result[status.lower()] = sum(
            i["downloadStatus"] == status for i in result["items"]
        )
    atomic_json(output / "manifest.json", result)
    atomic_json(
        output / "missing.json",
        [i["request"] for i in result["items"] if i["downloadStatus"] != "DOWNLOADED"],
    )
    review(output, result["items"])
    print(
        f"Downloaded: {result['downloaded']}; missing: {result['missing']}; "
        f"failed: {result['failed']}"
    )


def merge(paths, output):
    protect(output, paths)
    if read(paths[2]).get("v2Sha256") != digest(paths[1]):
        raise ValueError("V3 was built from a different V2 manifest")
    combined = load_manifests(paths)
    output.mkdir(parents=True, exist_ok=True)
    folder = output / "clips"
    folder.mkdir(exist_ok=True)
    items = []
    for row, parent, version in combined.values():
        record = {**row, "pipelineVersion": version}
        if row["downloadStatus"] == "DOWNLOADED":
            name = row["file"]
            if not re.fullmatch(r"clips/[a-f0-9]{40,64}\.mp3", name):
                raise ValueError("Unexpected clip path")
            original = parent / name
            sha = row["sha256"]
            if not re.fullmatch(r"[a-f0-9]{64}", sha) or digest(original) != sha:
                raise ValueError(f"Clip checksum differs: {original}")
            dest = folder / f"{sha}.mp3"
            if not dest.exists() or digest(dest) != sha:
                with tempfile.TemporaryDirectory(dir=folder) as temp:
                    pending = Path(temp) / "clip.mp3"
                    shutil.copyfile(original, pending)
                    if digest(pending) != sha:
                        raise ValueError("Copy checksum differs")
                    pending.replace(dest)
            record["file"] = f"clips/{dest.name}"
        items.append(record)
    summarize(
        output,
        {
            "schemaVersion": "native-audio-merged-1",
            "publicationApproved": False,
            "inputs": [digest(p) for p in paths],
            "items": items,
        },
    )


def build_aliases(paths, source, output):
    protected = {p.resolve() for p in [*paths, source]}
    if output.resolve() in protected:
        raise ValueError("Alias output would overwrite input")
    wanted = {
        key(row["request"]["hanzi"])
        for row, _, _ in load_manifests(paths).values()
        if row["downloadStatus"] != "DOWNLOADED"
    }
    mapping = {word: set() for word in wanted}
    opener = gzip.open if source.suffix == ".gz" else open
    with opener(source, "rt", encoding="utf-8-sig") as stream:
        for line in stream:
            if not line.strip():
                continue
            entry = json.loads(line)
            if entry.get("lang_code") not in {"zh", "cmn"}:
                continue
            word = entry.get("word")
            if not isinstance(word, str) or not word:
                continue
            forms = {key(word)}
            for form in entry.get("forms", []):
                if isinstance(form.get("form"), str) and set(form.get("tags", [])) & {
                    "Simplified-Chinese",
                    "Traditional-Chinese",
                }:
                    forms.add(key(form["form"]))
            for target in wanted & forms:
                mapping[target].update(forms - {target})
    result = {word: sorted(forms) for word, forms in sorted(mapping.items()) if forms}
    output.parent.mkdir(parents=True, exist_ok=True)
    atomic_json(output, result)
    print(f"Aliases found for {len(result)} of {len(wanted)} missing words")


def load_aliases(path):
    if not path:
        return {}
    data = read(path)
    if not isinstance(data, dict) or any(
        not isinstance(v, list) or any(not isinstance(s, str) for s in v)
        for v in data.values()
    ):
        raise ValueError("Aliases must be a JSON object mapping words to string lists")
    return data


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="action", required=True)
    idx = commands.add_parser("index")
    idx.add_argument("--catalog", type=Path, required=True)
    idx.add_argument("--contact", required=True)
    alias = commands.add_parser("aliases")
    alias.add_argument("--v1", type=Path, required=True)
    alias.add_argument("--v2", type=Path, required=True)
    alias.add_argument("--source", type=Path, required=True)
    alias.add_argument("--output", type=Path, required=True)
    for action in ("match", "download", "merge"):
        cmd = commands.add_parser(action)
        cmd.add_argument("--v1", type=Path, required=True)
        cmd.add_argument("--v2", type=Path, required=True)
        cmd.add_argument("--output", type=Path, required=True)
        if action == "merge":
            cmd.add_argument("--v3", type=Path, required=True)
        else:
            cmd.add_argument("--catalog", type=Path, required=True)
            cmd.add_argument("--aliases", type=Path)
            if action == "download":
                cmd.add_argument("--contact", required=True)
    args = parser.parse_args(argv)
    try:
        if args.action == "aliases":
            build_aliases([args.v1, args.v2], args.source, args.output)
        elif args.action == "merge":
            merge([args.v1, args.v2, args.v3], args.output)
        elif args.action == "match":
            match(
                [args.v1, args.v2],
                args.catalog,
                args.output,
                load_aliases(args.aliases),
            )
        else:
            with httpx.Client(
                timeout=30,
                follow_redirects=False,
                headers={"User-Agent": f"LaoBanNativeV3/0.1 ({args.contact})"},
            ) as http:
                if args.action == "index":
                    index(http, args.catalog)
                else:
                    return download(
                        http,
                        [args.v1, args.v2],
                        args.catalog,
                        args.output,
                        load_aliases(args.aliases),
                    )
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
