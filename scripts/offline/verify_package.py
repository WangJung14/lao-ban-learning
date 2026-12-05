"""Independent local/test offline package verifier. Never extracts untrusted ZIP paths."""

import argparse
import hashlib
import io
import struct
import unicodedata
import zlib
from datetime import datetime
import json
import re
import stat
import uuid
import zipfile
from pathlib import Path

LIMIT = 32 * 1024 * 1024
REQUIRED = {
    "words.json",
    "characters.json",
    "links.json",
    "taxonomy.json",
    "media-manifest.json",
}
EXT = {
    "MP3": "mp3",
    "PNG": "png",
    "JPEG": "jpg",
    "WEBP": "webp",
    "HANZI_WRITER_JSON": "json",
}
SHA = re.compile(r"[0-9a-f]{64}")


def require(value, reason):
    if not value:
        raise ValueError(reason)


def digest(data):
    return hashlib.sha256(data).hexdigest()


def unique_json(data):
    def pairs(items):
        result = {}
        for k, v in items:
            require(k not in result, "duplicate JSON key")
            result[k] = v
        return result

    return json.loads(data.decode("utf-8"), object_pairs_hook=pairs)


def identity(value):
    require(isinstance(value, str) and str(uuid.UUID(value)) == value, "invalid UUID")
    return value


def positive(value):
    require(type(value) is int and value > 0, "invalid positive integer")
    return value


def validate_created_at(value):
    require(
        isinstance(value, str)
        and re.fullmatch(
            r"\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:Z|[+-]\d{2}:\d{2})", value
        ),
        "invalid createdAt",
    )
    if not value.endswith("Z"):
        require(
            int(value[-5:-3]) < 24 and int(value[-2:]) < 60, "invalid timezone offset"
        )
    require(
        datetime.fromisoformat(value.replace("Z", "+00:00")).utcoffset() is not None,
        "createdAt requires timezone",
    )


def bounded_entry(raw, info, remaining):
    """Read raw compressed bytes, not ZipExtFile's declared-size-truncating stream."""
    require(0 < info.file_size <= remaining, "entry exceeds expanded budget")
    require(
        info.compress_type in (zipfile.ZIP_STORED, zipfile.ZIP_DEFLATED),
        "unsupported compression",
    )
    # Standard local header; data-descriptor ZIPs use the central directory sizes.
    offset = info.header_offset
    require(0 <= offset <= len(raw) - 30, "invalid local header")
    header = struct.unpack_from("<4s5H3I2H", raw, offset)
    require(
        header[0] == b"PK\x03\x04"
        and header[2] == info.flag_bits
        and header[3] == info.compress_type,
        "local header mismatch",
    )
    start = offset + 30 + header[-2] + header[-1]
    end = start + info.compress_size
    require(start <= end <= len(raw), "invalid compressed bounds")
    encoding = "utf-8" if info.flag_bits & 0x800 else "cp437"
    name = raw[offset + 30 : offset + 30 + header[-2]].decode(encoding)
    require(name == info.orig_filename, "local filename mismatch")
    if not info.flag_bits & 8:
        require(
            header[6] == info.CRC
            and header[7] == info.compress_size
            and header[8] == info.file_size,
            "local size/CRC mismatch",
        )
    else:
        descriptor = end + (4 if raw[end : end + 4] == b"PK\x07\x08" else 0)
        require(
            descriptor + 12 <= len(raw)
            and struct.unpack_from("<3I", raw, descriptor)
            == (info.CRC, info.compress_size, info.file_size),
            "data descriptor mismatch",
        )
    # Reject ZIP64 and unsupported flags in this bounded v1 format.
    require(not info.flag_bits & ~0x80E, "unsupported ZIP flags")
    limit = min(remaining, info.file_size)
    out = bytearray()
    if info.compress_type == zipfile.ZIP_STORED:
        require(info.compress_size == info.file_size, "stored size mismatch")
        out.extend(memoryview(raw)[start:end])
    else:
        decoder = zlib.decompressobj(-15)
        for cursor in range(start, end, 65536):
            block = raw[cursor : min(cursor + 65536, end)]
            while block:
                decoded = decoder.decompress(block, min(65536, limit - len(out) + 1))
                require(
                    len(out) + len(decoded) <= limit,
                    "expanded size exceeds declared budget",
                )
                out.extend(decoded)
                require(not decoder.unused_data, "trailing compressed bytes")
                block = decoder.unconsumed_tail
        # No unbounded flush: EOF is required and all output is drained via bounded calls.
        require(
            decoder.eof and not decoder.unconsumed_tail, "incomplete deflate stream"
        )
    require(
        len(out) == info.file_size and zlib.crc32(out) == info.CRC,
        "entry size or CRC mismatch",
    )
    return bytes(out)


def verify(path, expected):
    require(SHA.fullmatch(expected), "invalid expected archive checksum")
    require(0 < path.stat().st_size <= LIMIT, "archive size limit")
    with path.open("rb") as stream:
        raw = stream.read(LIMIT + 1)
    require(len(raw) <= LIMIT and digest(raw) == expected, "archive checksum mismatch")
    with zipfile.ZipFile(io.BytesIO(raw)) as archive:
        infos = archive.infolist()
        names = [i.filename for i in infos]
        require(
            len(names) == len(set(names)) and 6 <= len(names) <= 20006,
            "duplicate/invalid ZIP entries",
        )
        require(sum(i.file_size for i in infos) <= LIMIT, "expanded size limit")
        for i in infos:
            require(
                i.orig_filename == i.filename
                and not i.is_dir()
                and not i.flag_bits & 1
                and not stat.S_ISLNK(i.external_attr >> 16),
                "unsafe ZIP entry",
            )
            require(
                i.filename in REQUIRED | {"manifest.json"}
                or re.fullmatch(
                    r"media/[0-9a-f]{64}\.(mp3|png|jpg|webp|json)", i.filename
                ),
                "unexpected path",
            )
            # stdlib checks local filename and overlapping compressed intervals without reading payload.
            archive.open(i).close()
        require(REQUIRED | {"manifest.json"} <= set(names), "missing required entries")
        remaining = LIMIT

        def read(name):
            nonlocal remaining
            data = bounded_entry(raw, archive.getinfo(name), remaining)
            remaining -= len(data)
            return data

        manifest = unique_json(read("manifest.json"))
        require(
            set(manifest)
            == {
                "schemaVersion",
                "packageId",
                "levelId",
                "releaseId",
                "contentVersion",
                "contentDigest",
                "createdAt",
                "counts",
                "entries",
            },
            "invalid manifest fields",
        )
        require(
            type(manifest["schemaVersion"]) is int and manifest["schemaVersion"] == 1,
            "unknown schema",
        )
        for key in ("packageId", "levelId", "releaseId"):
            identity(manifest[key])
        require(SHA.fullmatch(manifest["contentDigest"]), "invalid content digest")
        require(
            isinstance(manifest["contentVersion"], str)
            and 1 <= len(manifest["contentVersion"]) <= 80,
            "invalid content version",
        )
        validate_created_at(manifest["createdAt"])
        entries = manifest["entries"]
        paths = [e["path"] for e in entries]
        require(
            paths == sorted(set(paths))
            and set(paths) == set(names) - {"manifest.json"},
            "manifest paths mismatch",
        )
        contents = {}
        descriptors = {}
        for e in entries:
            require(
                set(e) == {"path", "format", "sizeBytes", "sha256"},
                "invalid descriptor",
            )
            name = e["path"]
            size = positive(e["sizeBytes"])
            require(
                SHA.fullmatch(e["sha256"]) and archive.getinfo(name).file_size == size,
                "entry metadata mismatch",
            )
            data = read(name)
            require(
                len(data) == size and digest(data) == e["sha256"],
                "entry checksum mismatch",
            )
            if name in REQUIRED:
                require(e["format"] == "JSON", "invalid data format")
                contents[name] = unique_json(data)
            else:
                require(
                    e["format"] in EXT
                    and name == f"media/{e['sha256']}.{EXT[e['format']]}",
                    "media path/hash mismatch",
                )
                descriptors[name] = e
        counts = manifest["counts"]
        require(set(counts) == {"words", "characters", "links"}, "invalid counts")
        for key in counts:
            require(
                type(counts[key]) is int
                and counts[key] >= 0
                and isinstance(contents[key + ".json"], list)
                and len(contents[key + ".json"]) == counts[key],
                "count mismatch",
            )

        def entities(rows):
            result = {}
            for row in rows:
                key = identity(row["id"])
                require(key not in result, "duplicate entity identity")
                result[key] = positive(row["revisionNo"])
            return result

        words = entities(contents["words.json"])
        chars = entities(contents["characters.json"])
        links = set()
        positions = {}
        word_text = {r["id"]: r["hanzi"] for r in contents["words.json"]}
        char_text = {r["id"]: r["hanzi"] for r in contents["characters.json"]}
        for link in contents["links.json"]:
            w, c, pos = link["wordId"], link["characterId"], link["position"]
            require(
                w in words
                and c in chars
                and words[w] == link["wordRevisionNo"]
                and chars[c] == link["characterRevisionNo"]
                and type(pos) is int
                and pos >= 0
                and pos < len(word_text[w])
                and word_text[w][pos] == char_text[c]
                and (w, pos) not in links,
                "invalid pinned character link",
            )
            links.add((w, pos))
            positions.setdefault(w, []).append(pos)
        # Java publication validates UnicodeScript.HAN. Non-Han punctuation/spaces may have no link.
        for w, text in word_text.items():
            known_han = {
                i
                for i, c in enumerate(text)
                if c == "〇"
                or unicodedata.name(c, "").startswith(
                    ("CJK UNIFIED IDEOGRAPH", "CJK COMPATIBILITY IDEOGRAPH")
                )
            }
            require(known_han <= set(positions.get(w, [])), "missing Han positions")
        tax = contents["taxonomy.json"]
        require(
            isinstance(tax, list)
            and len(tax) == 1
            and tax[0]["levelId"] == manifest["levelId"],
            "invalid taxonomy",
        )
        topics = [identity(t["id"]) for t in tax[0]["topics"]]
        require(len(topics) == len(set(topics)), "duplicate topic")
        membership = [(m["wordId"], m["topicId"]) for m in tax[0]["memberships"]]
        require(
            len(membership) == len(set(membership))
            and all(w in words and t in topics for w, t in membership),
            "invalid topic membership",
        )
        used = set()
        audio, stroke = set(), set()
        for m in contents["media-manifest.json"]:
            require(
                m["entityType"] in ("WORD", "CHARACTER"), "invalid media entity type"
            )
            ids = words if m["entityType"] == "WORD" else chars
            require(ids.get(m["entityId"]) == m["revisionNo"], "unpinned media")
            identity(m["assetId"])
            require(m["path"] in descriptors, "missing media file")
            e = descriptors[m["path"]]
            require(
                all(m[k] == e[k] for k in ("format", "sha256", "sizeBytes")),
                "media descriptor mismatch",
            )
            used.add(m["path"])
            if (
                m["entityType"] == "WORD"
                and m["mediaType"] == "AUDIO"
                and m["isDefault"] is True
                and m["format"] == "MP3"
            ):
                audio.add(m["entityId"])
            if (
                m["entityType"] == "CHARACTER"
                and m["mediaType"] == "STROKE_DATA"
                and m["format"] == "HANZI_WRITER_JSON"
            ):
                stroke.add(m["entityId"])
        require(
            used == set(descriptors) and audio == set(words) and stroke == set(chars),
            "media coverage mismatch",
        )
    return {
        "packageId": manifest["packageId"],
        "counts": counts,
        "entries": len(entries),
        "archiveSha256": expected,
        "verified": True,
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive", type=Path)
    parser.add_argument("--sha256", required=True)
    args = parser.parse_args()
    try:
        print(json.dumps(verify(args.archive, args.sha256), ensure_ascii=False))
    except (
        ValueError,
        TypeError,
        KeyError,
        IndexError,
        OSError,
        zipfile.BadZipFile,
        zlib.error,
        RuntimeError,
        struct.error,
        OverflowError,
    ) as exc:
        print(json.dumps({"verified": False, "error": str(exc)}))
        return 2
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
