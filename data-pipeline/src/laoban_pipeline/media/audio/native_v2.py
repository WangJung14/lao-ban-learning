"""Local-only supplemental Mandarin audio matching from Kaikki JSONL."""

import argparse
import gzip
import hashlib
import html
import json
import re
import sqlite3
import subprocess
import sys
import tempfile
import unicodedata
from contextlib import closing
from pathlib import Path
from urllib.parse import quote, unquote, urlsplit

import httpx

MAX_BYTES = 12 * 1024 * 1024
API = "https://commons.wikimedia.org/w/api.php"


def pinyin_key(text):
    # Preserve explicit tone marks and numbers; never infer readings.
    return re.sub(r"[\s'’·-]+", "", unicodedata.normalize("NFC", text.lower()))


def allowed_url(url):
    if not isinstance(url, str):
        return False
    p = urlsplit(url)
    return (
        p.scheme == "https"
        and p.netloc == "upload.wikimedia.org"
        and p.path.startswith("/wikipedia/commons/")
        and p.path.lower().endswith(".mp3")
        and not p.query
        and not p.fragment
    )


def extract(entry):
    if entry.get("lang_code") not in {"zh", "cmn"}:
        return
    word = entry.get("word")
    if not isinstance(word, str) or not word:
        return
    aliases = {word}
    for form in entry.get("forms", []):
        if isinstance(form.get("form"), str) and set(form.get("tags", [])) & {
            "Simplified-Chinese",
            "Traditional-Chinese",
        }:
            aliases.add(form["form"])
    sounds = entry.get("sounds", [])
    readings = {
        pinyin_key(s["zh_pron"])
        for s in sounds
        if {"Mandarin", "Pinyin"} <= set(s.get("tags", []))
        and isinstance(s.get("zh_pron"), str)
    }
    for sound in sounds:
        tags = set(sound.get("tags", []))
        name, url = sound.get("audio"), sound.get("mp3_url")
        if (
            "Mandarin" not in tags
            or not tags & {"Standard", "Standard-Chinese"}
            or not isinstance(name, str)
            or not allowed_url(url)
            or not re.fullmatch(
                r"[^/\\|\x00-\x1f]{1,240}\.(?:ogg|oga|wav|mp3|flac)", name, re.I
            )
        ):
            continue
        stem = re.sub(r"^(?:zh|cmn)[-_]", "", Path(name).stem, flags=re.I)
        key = pinyin_key(stem)
        # Entry-level Pinyin does not prove a recording's reading.
        if key not in readings:
            key = ""
        for alias in sorted(aliases):
            yield (
                unicodedata.normalize("NFC", alias),
                word,
                key,
                name,
                url,
                json.dumps(sorted(readings), ensure_ascii=False),
            )


def atomic_json(path, data):
    with tempfile.NamedTemporaryFile(
        mode="w", encoding="utf-8", dir=path.parent, delete=False
    ) as f:
        tmp = Path(f.name)
        json.dump(data, f, ensure_ascii=False, indent=2)
    tmp.replace(path)


def digest(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()


def index(source, target):
    if source.resolve() == target.resolve():
        raise ValueError("Catalog cannot overwrite input")
    target.parent.mkdir(parents=True, exist_ok=True)
    fingerprint = digest(source)
    opener = gzip.open if source.suffix == ".gz" else open
    with tempfile.TemporaryDirectory(dir=target.parent) as tmp:
        db_path = Path(tmp) / "catalog.sqlite"
        with closing(sqlite3.connect(db_path)) as db, db:
            db.execute(
                "CREATE TABLE audio (word TEXT, headword TEXT, reading TEXT, "
                "filename TEXT, url TEXT, readings TEXT, "
                "PRIMARY KEY(word,headword,reading,filename,url,readings))"
            )
            db.execute("CREATE TABLE meta (sha256 TEXT NOT NULL)")
            db.execute("INSERT INTO meta VALUES (?)", (fingerprint,))
            with opener(source, "rt", encoding="utf-8-sig") as stream:
                for n, line in enumerate(stream, 1):
                    if not line.strip():
                        continue
                    try:
                        rows = list(extract(json.loads(line)))
                    except (ValueError, TypeError, AttributeError) as exc:
                        raise ValueError(f"Invalid JSONL record {n}") from exc
                    db.executemany(
                        "INSERT OR IGNORE INTO audio VALUES (?,?,?,?,?,?)", rows
                    )
            count = db.execute("SELECT COUNT(*) FROM audio").fetchone()[0]
            if not count:
                raise ValueError(
                    "No standard Mandarin recordings found; check source schema"
                )
        db_path.replace(target)
    print(f"Indexed {count} word/recording links; source SHA256: {fingerprint}")


def missing_items(manifest):
    if manifest.get("schemaVersion") != "native-audio-1":
        raise ValueError("Expected V1 download manifest (native-audio-1)")
    items = manifest["items"]
    ids = [i["request"]["id"] for i in items]
    if len(ids) != len(set(ids)):
        raise ValueError("Duplicate vocabulary IDs in V1")
    return [i["request"] for i in items if i["downloadStatus"] in {"MISSING", "FAILED"}]


def lookup(db, request):
    word = unicodedata.normalize("NFC", request["hanzi"])
    expected = pinyin_key(request["pinyin"])
    hits = []
    for row in db.execute(
        "SELECT * FROM audio WHERE word=? ORDER BY filename,url", (word,)
    ):
        reading = row["reading"]
        readings = json.loads(row["readings"])
        if reading and reading != expected:
            continue
        if not reading and readings and expected not in readings:
            continue
        hits.append(
            {
                "provider": "WIKIMEDIA_COMMONS",
                "headword": row["headword"],
                "filename": row["filename"],
                "url": row["url"],
                "matchType": "HANZI_PINYIN_FILENAME" if reading else "HANZI_ONLY",
                "sourceReadings": readings,
                "source": "https://en.wiktionary.org/wiki/" + quote(row["headword"]),
            }
        )
    hits.sort(key=lambda x: x["matchType"] != "HANZI_PINYIN_FILENAME")
    unique = {}
    for hit in hits:
        unique.setdefault((hit["filename"], hit["url"]), hit)
    return list(unique.values())


def protect_inputs(v1, catalog, output):
    root = output.resolve()
    if root == v1.parent.resolve() or v1.parent.resolve() in root.parents:
        raise ValueError("Use a separate output directory; V1 is protected")
    protected = {v1.resolve(), catalog.resolve()}
    paths = (
        "matches.json",
        "manifest.json",
        "missing.json",
        "review.html",
    )
    if protected & {(output / n).resolve() for n in paths}:
        raise ValueError("Output would overwrite an input")


def match(v1, catalog, output):
    protect_inputs(v1, catalog, output)
    original = json.loads(v1.read_text(encoding="utf-8-sig"))
    if not catalog.is_file():
        raise FileNotFoundError(catalog)
    with closing(sqlite3.connect(catalog)) as db:
        db.row_factory = sqlite3.Row
        fingerprint = db.execute("SELECT sha256 FROM meta").fetchone()[0]
        items = [
            {"request": r, "candidates": lookup(db, r)} for r in missing_items(original)
        ]
    data = {
        "schemaVersion": "native-match-2-supplement",
        "v1Sha256": digest(v1),
        "catalogSourceSha256": fingerprint,
        "publicationApproved": False,
        "items": items,
    }
    output.mkdir(parents=True, exist_ok=True)
    atomic_json(output / "matches.json", data)
    atomic_json(
        output / "missing.json",
        [i["request"] for i in items if not i["candidates"]],
    )
    matched = sum(bool(i["candidates"]) for i in items)
    print(f"Matched: {matched}; missing: {len(items) - matched}")
    return data


def metadata(http, filename):
    response = http.get(
        API,
        params={
            "action": "query",
            "format": "json",
            "formatversion": 2,
            "titles": "File:" + filename,
            "prop": "imageinfo",
            "iiprop": "url|extmetadata|mime|sha1",
        },
    )
    response.raise_for_status()
    pages = response.json()["query"]["pages"]
    info = pages[0].get("imageinfo", [])
    if not info:
        raise ValueError("Commons file metadata unavailable")
    info = info[0]
    ext = info.get("extmetadata", {})
    fields = {
        k: ext.get(k, {}).get("value")
        for k in ("Artist", "Credit", "LicenseShortName", "LicenseUrl")
    }
    if not fields["LicenseShortName"] or not fields["LicenseUrl"]:
        raise ValueError("License metadata unavailable")
    if not str(info.get("mime", "")).startswith(("audio/", "application/ogg")):
        raise ValueError("Not an audio file")
    return {
        **fields,
        "descriptionUrl": info.get("descriptionurl"),
        "originalSha1": info.get("sha1"),
    }


def validate_mp3(path):
    result = subprocess.run(
        [
            "ffprobe",
            "-v",
            "error",
            "-select_streams",
            "a:0",
            "-show_entries",
            "stream=codec_name:format=duration",
            "-of",
            "json",
            str(path),
        ],
        capture_output=True,
        text=True,
        timeout=30,
        check=True,
    )
    info = json.loads(result.stdout)
    duration = float(info["format"]["duration"])
    if info["streams"][0]["codec_name"] != "mp3" or not 0.05 <= duration <= 30:
        raise ValueError("Invalid MP3 or duration")
    subprocess.run(
        ["ffmpeg", "-v", "error", "-xerror", "-i", str(path), "-f", "null", "-"],
        capture_output=True,
        timeout=60,
        check=True,
    )
    return duration


def download_clip(http, candidate, output):
    url = candidate["url"]
    if not allowed_url(url):
        raise ValueError("Untrusted audio URL")
    name = candidate["filename"].replace(" ", "_").casefold()
    basename = unquote(urlsplit(url).path.rsplit("/", 1)[-1]).casefold()
    if basename not in {name, name + ".mp3"}:
        raise ValueError("Audio filename differs from Commons metadata request")
    meta = metadata(http, candidate["filename"])
    key = hashlib.sha256(url.encode()).hexdigest()
    clips = output / "clips"
    clips.mkdir(exist_ok=True)
    target = clips / (key + ".mp3")
    sidecar = clips / (key + ".json")
    if target.is_file() and sidecar.is_file():
        previous = json.loads(sidecar.read_text(encoding="utf-8"))
        if (
            previous.get("sha256") == digest(target)
            and previous.get("metadata") == meta
        ):
            return target, previous["sha256"], validate_mp3(target), meta
    with tempfile.TemporaryDirectory(dir=clips) as tmp:
        pending = Path(tmp) / "clip.mp3"
        with http.stream("GET", url) as response, pending.open("wb") as f:
            response.raise_for_status()
            size = 0
            for chunk in response.iter_bytes():
                size += len(chunk)
                if size > MAX_BYTES:
                    raise ValueError("Audio too large")
                f.write(chunk)
        duration = validate_mp3(pending)
        sha = digest(pending)
        pending.replace(target)
    atomic_json(sidecar, {"sha256": sha, "metadata": meta})
    return target, sha, duration, meta


def review(output, items):
    rows = []
    for item in items:
        req = item["request"]
        path = item.get("file", "")
        audio = ""
        if re.fullmatch(r"clips/[a-f0-9]{64}\.mp3", path):
            audio = f'<audio controls preload="none" src="{path}"></audio>'
        label = html.escape(req["hanzi"] + " — " + req["pinyin"])
        status = html.escape(
            item["downloadStatus"] + " " + item.get("selected", {}).get("matchType", "")
        )
        rows.append(f"<tr><td>{label}</td><td>{status}</td><td>{audio}</td></tr>")
    (output / "review.html").write_text(
        '<!doctype html><html lang="vi"><meta charset="utf-8">'
        "<title>Native V2 supplement</title>"
        "<style>body{font:16px system-ui;margin:24px}td{padding:8px}</style>"
        "<h1>Native V2 — pending review</h1>"
        "<p>Local preview only. No pronunciation or publication approval.</p>"
        "<table><tr><th>Word / Pinyin</th><th>Status</th><th>Audio</th></tr>"
        + "".join(rows)
        + "</table></html>",
        encoding="utf-8",
    )


def download(v1, catalog, output, contact):
    # Recompute candidates from the catalog, not editable match URLs.
    data = match(v1, catalog, output)
    subprocess.run(["ffprobe", "-version"], capture_output=True, check=True)
    subprocess.run(["ffmpeg", "-version"], capture_output=True, check=True)
    items = []
    with httpx.Client(
        timeout=30,
        follow_redirects=False,
        headers={"User-Agent": f"LaoBanLearningNativeV2/0.1 ({contact})"},
    ) as http:
        for entry in data["items"]:
            record = {
                **entry,
                "qualityStatus": "PENDING_REVIEW",
                "downloadStatus": "MISSING",
            }
            for candidate in entry["candidates"]:
                try:
                    target, sha, duration, meta = download_clip(http, candidate, output)
                except (
                    httpx.HTTPError,
                    OSError,
                    ValueError,
                    KeyError,
                    IndexError,
                    subprocess.SubprocessError,
                ) as exc:
                    record.update(downloadStatus="FAILED", error=str(exc))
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
    result = {**data, "schemaVersion": "native-audio-2-supplement", "items": items}
    for status in ("DOWNLOADED", "MISSING", "FAILED"):
        result[status.lower()] = sum(i["downloadStatus"] == status for i in items)
    atomic_json(output / "manifest.json", result)
    atomic_json(
        output / "missing.json",
        [i["request"] for i in items if i["downloadStatus"] != "DOWNLOADED"],
    )
    review(output, items)
    print(
        f"Downloaded: {result['downloaded']}; missing: {result['missing']}; "
        f"failed: {result['failed']}"
    )
    return int(bool(result["failed"]))


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="action", required=True)
    idx = sub.add_parser("index")
    idx.add_argument("--source", type=Path, required=True)
    idx.add_argument("--catalog", type=Path, required=True)
    for name in ("match", "download"):
        cmd = sub.add_parser(name)
        cmd.add_argument("--v1", type=Path, required=True)
        cmd.add_argument("--catalog", type=Path, required=True)
        cmd.add_argument("--output", type=Path, required=True)
        if name == "download":
            cmd.add_argument(
                "--contact", required=True, help="Wikimedia user agent contact"
            )
    args = parser.parse_args(argv)
    try:
        if args.action == "index":
            index(args.source, args.catalog)
        elif args.action == "match":
            match(args.v1, args.catalog, args.output)
        else:
            return download(args.v1, args.catalog, args.output, args.contact)
        return 0
    except (
        ValueError,
        OSError,
        KeyError,
        TypeError,
        sqlite3.Error,
        subprocess.SubprocessError,
    ) as exc:
        print(f"Error: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
