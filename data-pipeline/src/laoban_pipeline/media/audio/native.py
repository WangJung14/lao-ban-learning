"""Private, pinned native Mandarin audio catalog and batch matching."""

import hashlib
import html
import json
import re
import sqlite3
import tempfile
import time
import unicodedata
from contextlib import closing
from dataclasses import asdict
from pathlib import Path
from urllib.parse import quote

import httpx

from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.reader import read_json
from laoban_pipeline.reports import write_json

from .encoding import MAX_AUDIO_BYTES, Mp3Encoder
from .models import AudioRequest
from .requests import read_requests

REPO = "hugolpz/audio-cmn"
REVISION = "f759a0f18f27690742957619e1248ed91e9b3f2c"
TREES = {
    "hsk": "7c5a6c1c24482b939467bf4dd017537cdbcb2196",
    "syllabs": "d71f614d2064bb94e0d500a9695598c40e8d0c56",
}
SHA1 = re.compile(r"[0-9a-f]{40}")
SYLLABLE = re.compile(r"[a-zv]+[1-5]")
TONE_MARKS = {"\u0304": "1", "\u0301": "2", "\u030c": "3", "\u0300": "4"}
DEFAULT_CATALOG = Path("data/media/native-catalog.sqlite")


def single_pinyin(value: str) -> str | None:
    """Normalize only one explicit syllable; never guess missing syllable boundaries."""
    value = unicodedata.normalize("NFC", value.strip().lower()).replace("u:", "ü")
    value = value.replace("ü", "v")
    tone = None
    letters = []
    for char in unicodedata.normalize("NFD", value):
        if char in TONE_MARKS:
            if tone is not None:
                return None
            tone = TONE_MARKS[char]
        elif char == "\u0308" and letters and letters[-1] == "u":
            letters[-1] = "v"
        elif "a" <= char <= "z":
            if tone is not None and not letters:
                return None
            letters.append(char)
        elif char in "012345" and value.endswith(char):
            if tone is not None:
                return None
            tone = "5" if char == "0" else char
        else:
            return None
    result = "".join(letters) + (tone or "5")
    return result if SYLLABLE.fullmatch(result) else None


def read_native_requests(path: Path) -> list[AudioRequest]:
    _, raw = read_json(path)
    if isinstance(raw, list) and raw and isinstance(raw[0], dict):
        if "meaning_vi" in raw[0]:
            try:
                requests = [
                    AudioRequest(str(row["id"]), row["hanzi"], row["pinyin"])
                    for row in raw
                ]
            except (KeyError, TypeError):
                raise PipelineError("Invalid raw vocabulary row") from None
            if len(requests) > 10000 or len({r.id for r in requests}) != len(requests):
                raise PipelineError("Expected 1–10000 unique vocabulary IDs")
            return requests
    return read_requests(path)


def client() -> httpx.Client:
    return httpx.Client(
        timeout=30,
        follow_redirects=False,
        headers={"User-Agent": "LaoBanLearning-native-audio/0.1"},
    )


def fetch_bytes(http: httpx.Client, url: str, limit: int) -> bytes:
    for attempt in range(3):
        with http.stream("GET", url) as response:
            if response.status_code in {429, 502, 503, 504} and attempt < 2:
                retry = response.headers.get("Retry-After", "")
                if retry.isdigit() and int(retry) > 60:
                    response.raise_for_status()
                time.sleep(int(retry) if retry.isdigit() else 2 ** (attempt + 1))
                continue
            response.raise_for_status()
            result = bytearray()
            for chunk in response.iter_bytes():
                result.extend(chunk)
                if len(result) > limit:
                    raise PipelineError("Source response exceeds size limit")
            return bytes(result)
    raise PipelineError("Source unavailable")


def catalog(path: Path) -> sqlite3.Connection:
    path.parent.mkdir(parents=True, exist_ok=True)
    db = sqlite3.connect(path)
    db.row_factory = sqlite3.Row
    db.execute(
        "CREATE TABLE IF NOT EXISTS native_audio ("
        "kind TEXT NOT NULL, label TEXT NOT NULL, filename TEXT NOT NULL, "
        "blob TEXT NOT NULL, size INTEGER NOT NULL, revision TEXT NOT NULL, "
        "PRIMARY KEY (kind, filename, revision))"
    )
    db.execute(
        "CREATE INDEX IF NOT EXISTS native_lookup "
        "ON native_audio (revision, kind, label)"
    )
    return db


def parse_tree(kind: str, tree: dict) -> list[tuple]:
    if kind not in TREES or tree.get("sha") != TREES[kind] or tree.get("truncated"):
        raise PipelineError("Source index is incomplete or revision differs")
    rows = []
    for item in tree["tree"]:
        name = item.get("path", "")
        if item.get("type") != "blob" or not name.startswith("cmn-"):
            continue
        if not name.endswith(".mp3"):
            continue
        label = unicodedata.normalize("NFC", name[4:-4])
        size = item.get("size")
        blob = item.get("sha", "")
        if (
            not label
            or any(c in name for c in "/\\")
            or not SHA1.fullmatch(blob)
            or not isinstance(size, int)
            or not 0 < size <= MAX_AUDIO_BYTES
        ):
            continue
        if kind == "syllabs" and not SYLLABLE.fullmatch(label):
            continue
        rows.append((kind, label, name, blob, size, REVISION))
    if not rows:
        raise PipelineError("Empty source index")
    return rows


def index_source(path: Path) -> int:
    rows = []
    with client() as http:
        for kind, tree_sha in TREES.items():
            url = f"https://api.github.com/repos/{REPO}/git/trees/{tree_sha}"
            data = json.loads(fetch_bytes(http, url, 8 * 1024 * 1024))
            rows.extend(parse_tree(kind, data))
    with closing(catalog(path)) as db, db:
        db.execute("DELETE FROM native_audio WHERE revision = ?", (REVISION,))
        db.executemany("INSERT INTO native_audio VALUES (?, ?, ?, ?, ?, ?)", rows)
    return len(rows)


def candidates(db: sqlite3.Connection, request: AudioRequest) -> list[dict]:
    def lookup(kind, label):
        return db.execute(
            "SELECT * FROM native_audio WHERE revision = ? AND kind = ? "
            "AND label = ? ORDER BY filename",
            (REVISION, kind, label),
        ).fetchall()

    hits = []
    if len(request.hanzi) == 1 and "\u3400" <= request.hanzi <= "\u9fff":
        reading = single_pinyin(request.pinyin)
        if reading:
            hits.extend((r, "SYLLABLE_PINYIN") for r in lookup("syllabs", reading))
    hits.extend((r, "HANZI_ONLY") for r in lookup("hsk", request.hanzi))
    return [
        {
            "kind": row["kind"],
            "filename": row["filename"],
            "blob": row["blob"],
            "size": row["size"],
            "matchType": match_type,
            "revision": REVISION,
            "provider": "AUDIO_CMN",
            "speaker": "Chen Wang" if row["kind"] == "syllabs" else "Yue Tan",
            "license": "CC BY-SA (source README; version unverified)",
            "source": f"https://github.com/{REPO}/blob/{REVISION}/README.md",
        }
        for row, match_type in hits
    ]


def match_source(source: Path, db_path: Path, output: Path) -> dict:
    requests = read_native_requests(source)
    with closing(catalog(db_path)) as db:
        if not db.execute(
            "SELECT 1 FROM native_audio WHERE revision = ?", (REVISION,)
        ).fetchone():
            raise PipelineError("Run media index-sources first")
        items = []
        for request in requests:
            hits = candidates(db, request)
            items.append(
                {
                    "request": asdict(request),
                    "candidates": hits,
                    "matchStatus": hits[0]["matchType"] if hits else "MISSING",
                    "qualityStatus": "PENDING_REVIEW",
                }
            )
    result = {
        "schemaVersion": "native-match-1",
        "revision": REVISION,
        "inputSha256": hashlib.sha256(source.read_bytes()).hexdigest(),
        "items": items,
        "matched": sum(bool(item["candidates"]) for item in items),
        "missing": sum(not item["candidates"] for item in items),
        "publicationApproved": False,
    }
    if source.resolve() == (output / "matches.json").resolve():
        raise PipelineError("Output would overwrite source")
    write_json(output / "matches.json", result)
    return result


def git_blob_hash(data: bytes) -> str:
    return hashlib.sha1(
        f"blob {len(data)}\0".encode("ascii") + data, usedforsecurity=False
    ).hexdigest()


def download_one(http, db, encoder, root, candidate):
    kind = candidate["kind"]
    name = candidate["filename"]
    row = db.execute(
        "SELECT * FROM native_audio WHERE revision = ? AND kind = ? AND filename = ?",
        (REVISION, kind, name),
    ).fetchone()
    if (
        row is None
        or kind not in TREES
        or row["blob"] != candidate["blob"]
        or not SHA1.fullmatch(row["blob"])
        or any(c in name for c in "/\\")
    ):
        raise PipelineError("Candidate differs from pinned catalog")
    folder = root / "clips"
    folder.mkdir(parents=True, exist_ok=True)
    # Cache by pinned Git blob identity; retain the original recording bytes.
    target = folder / (row["blob"] + ".mp3")
    if target.is_file() and target.stat().st_size == row["size"]:
        data = target.read_bytes()
        if git_blob_hash(data) == row["blob"]:
            metrics = encoder.validate(target)
            return target, data, metrics, True
    url = (
        f"https://raw.githubusercontent.com/{REPO}/{REVISION}/64k/"
        f"{kind}/{quote(name, safe='')}"
    )
    data = fetch_bytes(http, url, MAX_AUDIO_BYTES)
    if len(data) != row["size"] or git_blob_hash(data) != row["blob"]:
        raise PipelineError("Source recording checksum differs")
    with tempfile.TemporaryDirectory(dir=folder) as temporary:
        pending = Path(temporary) / "clip.mp3"
        pending.write_bytes(data)
        metrics = encoder.validate(pending)
        pending.replace(target)
    return target, data, metrics, False


def download_matches(source: Path, db_path: Path, output: Path) -> dict:
    _, raw = read_json(source)
    if (
        not isinstance(raw, dict)
        or raw.get("schemaVersion") != "native-match-1"
        or raw.get("revision") != REVISION
    ):
        raise PipelineError("Expected pinned native matching manifest")
    if source.resolve() == (output / "manifest.json").resolve():
        raise PipelineError("Output would overwrite source")
    encoder = Mp3Encoder()
    results = []
    with client() as http, closing(catalog(db_path)) as db:
        if not db.execute(
            "SELECT 1 FROM native_audio WHERE revision = ?", (REVISION,)
        ).fetchone():
            raise PipelineError("Run media index-sources first")
        for item in raw["items"]:
            request = AudioRequest(**item["request"])
            # Recompute matches rather than trust editable URLs or candidate order.
            hits = candidates(db, request)
            record = {
                "request": asdict(request),
                "candidates": hits,
                "qualityStatus": "PENDING_REVIEW",
                "downloadStatus": "MISSING",
            }
            if hits:
                for candidate in hits:
                    try:
                        target, data, metrics, cached = download_one(
                            http, db, encoder, output, candidate
                        )
                    except (httpx.HTTPError, PipelineError, OSError) as exc:
                        record["error"] = str(exc)
                        record["downloadStatus"] = "FAILED"
                        continue
                    record.update(
                        {
                            "selected": candidate,
                            "file": f"clips/{target.name}",
                            "sha256": hashlib.sha256(data).hexdigest(),
                            "metrics": asdict(metrics),
                            "cacheHit": cached,
                            "downloadStatus": "DOWNLOADED",
                        }
                    )
                    record.pop("error", None)
                    break
            results.append(record)
            print(f"{request.id}: {record['downloadStatus']}", flush=True)
    manifest = {
        "schemaVersion": "native-audio-1",
        "revision": REVISION,
        "items": results,
        "publicationApproved": False,
        "downloaded": sum(r["downloadStatus"] == "DOWNLOADED" for r in results),
        "missing": sum(r["downloadStatus"] == "MISSING" for r in results),
        "failed": sum(r["downloadStatus"] == "FAILED" for r in results),
    }
    write_json(output / "manifest.json", manifest)
    write_review(output, results)
    return manifest


def write_review(output: Path, items: list[dict]) -> None:
    rows = []
    for item in items:
        request = item["request"]
        label = html.escape(f"{request['hanzi']} — {request['pinyin']}")
        status = html.escape(item["downloadStatus"])
        path = item.get("file", "")
        audio = ""
        if re.fullmatch(r"clips/[0-9a-f]{40}\.mp3", path):
            audio = f'<audio controls preload="none" src="{path}"></audio>'
        match = html.escape(item.get("selected", {}).get("matchType", ""))
        rows.append(
            f"<tr><td>{label}</td><td>{status} {match}</td><td>{audio}</td></tr>"
        )
    page = (
        '<!doctype html><html lang="vi"><meta charset="utf-8">'
        "<title>Lao Ban Native Audio Review</title>"
        "<style>body{font:16px system-ui;margin:24px}"
        "td,th{padding:10px;border-bottom:1px solid #ddd}"
        "table{border-collapse:collapse;width:100%}</style>"
        "<h1>Native Audio Review</h1>"
        "<p>Local preview only. No pronunciation or publication approval.</p>"
        "<table><tr><th>Word / Pinyin</th><th>Status</th><th>Audio</th></tr>"
        + "".join(rows)
        + "</table></html>"
    )
    (output / "review.html").write_text(page, encoding="utf-8")


def add_native_commands(actions) -> None:
    index = actions.add_parser("index-sources", help="Index pinned audio-cmn")
    index.add_argument("--catalog", type=Path, default=DEFAULT_CATALOG)
    for name in ("match-audio", "download-audio"):
        command = actions.add_parser(name)
        command.add_argument("--catalog", type=Path, default=DEFAULT_CATALOG)
        command.add_argument("--input", type=Path, required=True)
        command.add_argument("--output", type=Path, required=True)


def native_command(args) -> int:
    try:
        if args.media_action == "index-sources":
            print(f"Indexed {index_source(args.catalog)} recordings")
            return 0
        if args.media_action == "match-audio":
            result = match_source(args.input, args.catalog, args.output)
            print(f"Matched: {result['matched']}; missing: {result['missing']}")
            print(args.output / "matches.json")
            return 0
        result = download_matches(args.input, args.catalog, args.output)
        print(
            f"Downloaded: {result['downloaded']}; missing: {result['missing']}; "
            f"failed: {result['failed']}"
        )
        print(args.output / "review.html")
        return 1 if result["failed"] else 0
    except httpx.HTTPError as exc:
        raise PipelineError(f"Source request failed: {exc}") from None
