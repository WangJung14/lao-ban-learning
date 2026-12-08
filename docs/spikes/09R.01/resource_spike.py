"""Synthetic size probe; not valid catalog/learning packages or media."""

import hashlib
import io
import json
import random
import zipfile

MIB = 1048576
SHAPES = [(504, 300, 828), (10000, 1000, 19000), (50000, 5000, 95000)]
KINDS = ["H2M", "M2H", "H2P", "A2H"]


def enc(x):
    return json.dumps(
        x, ensure_ascii=False, separators=(",", ":"), sort_keys=True
    ).encode()


def sha(x):
    return hashlib.sha256(x).hexdigest()


def measure(files):
    buf = io.BytesIO()
    entries = []
    with zipfile.ZipFile(
        buf, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=1
    ) as z:
        for name, records in files.items():
            data = enc(records)
            z.writestr(name, data)
            entries.append(dict(path=name, sizeBytes=len(data), sha256=sha(data)))
        manifest = enc(dict(probeOnly=True, entries=entries))
        z.writestr("manifest.json", manifest)
    with zipfile.ZipFile(buf) as z:
        expanded = sum(i.file_size for i in z.infolist())
        assert expanded == sum(e["sizeBytes"] for e in entries) + len(manifest)
        assert z.testzip() is None
    return dict(zipBytes=len(buf.getbuffer()), expandedBytes=expanded)


def run():
    rows = []
    for n, c, link_count in SHAPES:
        rng = random.Random(912026)

        def ids(k):
            return [f"{rng.getrandbits(128):032x}" for _ in range(k)]

        w, h, t, r, a, q, ru, ca = map(ids, [n, c, n, n, n + c, n * 4, n * 4, n])
        catalog = measure(
            {
                "words.json": [
                    [w[i], 1, chr(0x4E00 + i % 20902), "ni3", "Nghĩa mẫu " + str(i)]
                    for i in range(n)
                ],
                "characters.json": [
                    [h[i], 1, chr(0x4E00 + i), "ni3", "Chữ mẫu " + str(i)]
                    for i in range(c)
                ],
                "links.json": [
                    [w[i % n], 1, i // n, h[i % c], 1] for i in range(link_count)
                ],
                "taxonomy.json": [["topic", i] for i in range(20)],
                "media-manifest.json": [
                    [
                        a[i],
                        w[i] if i < n else h[i - n],
                        1,
                        sha(a[i].encode()),
                        12288 if i < n else 4096,
                    ]
                    for i in range(n + c)
                ],
            }
        )
        companion = measure(
            {
                "targets.json": [
                    [
                        t[i],
                        1,
                        w[i],
                        1,
                        "Nghĩa mục tiêu " + str(i),
                        "Ranh giới nghĩa " + str(i),
                        sha(t[i].encode()),
                    ]
                    for i in range(n)
                ],
                "readings.json": [
                    [r[i], 1, t[i], "LEXICAL", [["ni", 3]], a[i], 1] for i in range(n)
                ],
                "rubrics.json": [
                    [
                        ru[i * 4 + k],
                        1,
                        t[i],
                        r[i],
                        kind,
                        [t[i]],
                        "Giải thích " + str(i),
                        sha(ru[i * 4 + k].encode()),
                    ]
                    for i in range(n)
                    for k, kind in enumerate(KINDS)
                ],
                "templates.json": [
                    [
                        q[i * 4 + k],
                        1,
                        t[i],
                        kind,
                        r[i],
                        ru[i * 4 + k],
                        1,
                        "Ngữ cảnh " + str(i),
                        [t[(i + j) % n] for j in range(4)],
                        sha(q[i * 4 + k].encode()),
                    ]
                    for i in range(n)
                    for k, kind in enumerate(KINDS)
                ],
                "cards.json": [
                    [ca[i], 1, t[i], "H2M", ru[i * 4], "research-only"]
                    for i in range(n)
                ],
                "policies.json": [["research-only", "FSRS-6", "0.90", False]],
            }
        )
        media = {
            name: n * au + c * st + ((n + 9) // 10) * im
            for name, au, st, im in [
                ("lean", 8192, 2048, 0),
                ("base", 12288, 4096, 0),
                ("image-heavy", 24576, 8192, 40960),
            ]
        }
        totals = {
            k: catalog["expandedBytes"] + companion["expandedBytes"] + v
            for k, v in media.items()
        }
        rows.append(
            dict(
                words=n,
                characters=c,
                links=link_count,
                templates=4 * n,
                catalogText=catalog,
                companion=companion,
                mediaAssumedBytes=media,
                combinedExpandedEstimatedBytes=totals,
                combinedFits32MiB={k: v <= 32 * MIB for k, v in totals.items()},
                combinedFits500MiB={k: v <= 500 * MIB for k, v in totals.items()},
            )
        )
    return dict(
        scope="compact positional synthetic text proxy, one bundle per kind; real ZIP bytes only for text; no media files or valid content; image association metadata omitted",
        rows=rows,
    )


if __name__ == "__main__":
    print(json.dumps(run(), indent=2))
