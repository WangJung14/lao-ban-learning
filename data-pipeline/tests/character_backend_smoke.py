"""Synthetic real-API smoke, isolated by run_backend_smoke.sh."""

import os
from types import SimpleNamespace
from unittest.mock import patch

from laoban_pipeline.character_analysis import analyze
from laoban_pipeline.character_enrichment import enrich
from laoban_pipeline.character_import import import_metadata, prepare_review
from laoban_pipeline.character_links import associate_words
from laoban_pipeline.character_media import (
    CharacterMediaClient,
    associate_strokes,
    review_queue,
    upload_strokes,
)
from laoban_pipeline.character_sources import build_index
from laoban_pipeline.character_stroke import load_manifest, preflight
from laoban_pipeline.character_verification import verify_coverage
from laoban_pipeline.client import UncertainRequest
from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.media.hybrid.checkpoint import HybridCheckpoint, fingerprint
from laoban_pipeline.media.hybrid.review import review_apply
from laoban_pipeline.reader import read_json
from laoban_pipeline.reports import write_json

# Artificial paths and stroke counts: NEVER use as linguistic content.
FIXTURES = {
    "你": [("nǐ", "Bạn")],
    "好": [("hǎo", "Tốt")],
    "谢": [("xiè", "Cảm ơn"), ("xie", "Cảm ơn")],
}


def require(condition, message):
    if not condition:
        raise AssertionError(message)


def synthetic_plan(root, prepared):
    import json

    source = root / "synthetic-stroke-source"
    source.mkdir()
    dictionary = root / "synthetic-characters.jsonl"
    unihan = root / "synthetic-unihan.txt"
    rows = []
    unihan_lines = []
    reviewed = []
    for i, (hanzi, pairs) in enumerate(FIXTURES.items(), start=1):
        pinyin = [pair[0] for pair in pairs]
        rows.append(json.dumps({"character": hanzi, "pinyin": pinyin, "radical": ""}))
        unihan_lines.append(f"U+{ord(hanzi):04X}\tkMandarin\t{pinyin[0]}")
        unihan_lines.append(f"U+{ord(hanzi):04X}\tkTotalStrokes\t1")
        write_json(
            source / f"{hanzi}.json",
            {
                "strokes": [f"M 0 0 L {i} {i}"],
                "medians": [[[0, 0], [i, i]]],
            },
        )
        reviewed.append(
            {
                "hanzi": hanzi,
                "approved": True,
                "evidence": "Synthetic CI fixture, not linguistic approval",
                "metadata": {
                    "traditional": "",
                    "readings": [{"pinyin": p, "meaningVi": vi} for p, vi in pairs],
                    "strokeCount": 1,
                    "radical": "",
                    "meaningVi": pairs[0][1],
                    "notes": "Synthetic fixture",
                },
            }
        )
    dictionary.write_text("\n".join(rows) + "\n", encoding="utf-8")
    unihan.write_text("\n".join(unihan_lines) + "\n", encoding="utf-8")
    inventory = analyze(prepared)
    index = build_index(
        inventory,
        SimpleNamespace(
            dictionary=dictionary,
            dictionary_version="fixture",
            unihan=[unihan],
            unihan_version="fixture",
            strokes=source,
            stroke_version="fixture-v1",
            vietnamese=None,
        ),
    )
    index_file = root / "character-index.json"
    write_json(index_file, index)
    metadata_review = root / "character-review.json"
    write_json(
        metadata_review,
        {
            "schemaVersion": "character-metadata-review-1",
            "enrichmentFingerprint": fingerprint(enrich(inventory, index)),
            "items": reviewed,
        },
    )
    plan = prepare_review(prepared, index_file, metadata_review)
    permission_file = root / "stroke-storage-permissions.json"
    write_json(
        permission_file,
        {
            "schemaVersion": "character-stroke-storage-1",
            "planFingerprint": fingerprint(plan),
            "items": {
                hanzi: {
                    "allowStorage": True,
                    "sha256": item["stroke"]["sha256"],
                    "sourceReference": f"synthetic-fixture:{hanzi}",
                    "licenseReference": "internal-synthetic-fixture",
                    "evidence": "Locally generated synthetic path",
                }
                for hanzi, item in plan["items"].items()
            },
        },
    )
    folder = root / "character-stroke-manifest"
    folder.mkdir()
    manifest_file = folder / "manifest.json"
    write_json(manifest_file, preflight(plan, source, permission_file, folder))
    manifest = load_manifest(plan, manifest_file, permission_file)
    return plan, manifest, folder


def character_smoke(root, prepared, mappings, level, draft, base_url):
    plan, manifest, folder = synthetic_plan(root, prepared)
    with CharacterMediaClient(base_url) as client:
        client.login(
            os.environ["LAOBAN_ADMIN_EMAIL"], os.environ["LAOBAN_ADMIN_PASSWORD"]
        )
        with HybridCheckpoint(root / "character-metadata.sqlite") as store:
            first = import_metadata(client, store, plan, level, draft)
            require(len(first["items"]) == 3, "Metadata count differs")
            require(
                import_metadata(client, store, plan, level, draft) == first,
                "Metadata replay changed revision",
            )
        state = root / "character-strokes.sqlite"
        with HybridCheckpoint(state) as store:
            uploaded = upload_strokes(
                client, store, plan, manifest, folder, level, draft
            )
            require(uploaded["verifiedAssets"] == 3, "Stroke upload failed")
            try:
                associate_strokes(client, store, plan, manifest, level, draft)
            except PipelineError:
                pass
            else:
                raise AssertionError("Pending stroke review bypassed")
            queue = review_queue(client, store)
            decisions = root / "stroke-quality-decisions.json"
            write_json(
                decisions,
                {
                    "schemaVersion": "hybrid-review-decisions-1",
                    "runId": queue["runId"],
                    "items": [
                        {
                            "sourceId": row["sourceId"],
                            "assetId": row["assetId"],
                            "sha256": row["sha256"],
                            "slot": "review",
                            "decision": "APPROVED",
                            "expectedRowVersion": row["rowVersion"],
                            "reason": "Synthetic CI only",
                            "evidence": "Artificial fixture",
                        }
                        for row in queue["items"]
                    ],
                },
            )
            review_apply(client, store, {"levelId": level, "draftId": draft}, decisions)
            replace = client.replace_stroke

            def lost_response(ident, revision, items):
                replace(ident, revision, items)
                raise UncertainRequest("Synthetic lost stroke response")

            with patch.object(client, "replace_stroke", side_effect=lost_response):
                try:
                    associate_strokes(client, store, plan, manifest, level, draft)
                except UncertainRequest:
                    pass
                else:
                    raise AssertionError("Expected lost response")
        with HybridCheckpoint(state) as store:
            strokes = associate_strokes(client, store, plan, manifest, level, draft)
            require(len(strokes["items"]) == 3, "Stroke association failed")
            require(
                associate_strokes(client, store, plan, manifest, level, draft)
                == strokes,
                "Stroke replay changed revision",
            )
        _, export = read_json(mappings)
        previous = {
            row["wordId"]: client.word_media(row["wordId"], draft)
            for row in export["items"]
        }
        context = root / "character-context.json"
        readings = {"你好": ["nǐ", "hǎo"], "谢谢": ["xiè", "xie"]}
        write_json(
            context,
            {
                "schemaVersion": "character-context-review-1",
                "planFingerprint": fingerprint(plan),
                "items": [
                    {
                        "sourceId": row["sourceId"],
                        "hanzi": row["hanzi"],
                        "pinyin": row["pinyin"],
                        "approved": True,
                        "readings": [
                            {
                                "position": pos,
                                "hanzi": char,
                                "reading": value,
                                "evidence": "Synthetic context fixture",
                            }
                            for pos, (char, value) in enumerate(
                                zip(row["hanzi"], readings[row["hanzi"]], strict=True)
                            )
                        ],
                    }
                    for row in export["items"]
                ],
            },
        )
        with HybridCheckpoint(root / "character-words.sqlite") as store:
            args = (
                client,
                store,
                plan,
                manifest,
                strokes,
                prepared,
                mappings,
                "synthetic-ci",
                level,
                draft,
                context,
            )
            result = associate_words(*args)
            require(result["wordsVerified"] == 2, "Word count differs")
            require(result["linksVerified"] == 4, "Link count differs")
            require(
                associate_words(*args) == result, "Word link replay changed revision"
            )
        for word, before in previous.items():
            after = client.word_media(word, draft)
            require(after["audio"] == before["audio"], "Existing audio changed")
            require(after["images"] == before["images"], "Existing image changed")
            require(
                after["revisionNo"] == before["revisionNo"] + 1, "Unexpected revision"
            )
        coverage = client.coverage(level, draft)
        require(coverage["charactersWithStroke"] == 3, "Stroke coverage differs")
        verification_args = (
            client,
            plan,
            manifest,
            strokes,
            prepared,
            mappings,
            "synthetic-ci",
            level,
            draft,
            context,
            root / "hybrid-verify" / "coverage.json",
        )
        report = verify_coverage(*verification_args)
        require(report["fullAcceptance"], "Independent coverage verification failed")
        require(report["verified"]["links"] == 4, "Verified link count differs")
        sample = verify_coverage(*verification_args, scope="sample")
        require(
            sample["scopePassed"] and not sample["fullAcceptance"],
            "Sample must not be full acceptance",
        )
        with patch.object(client, "preview_audio_hash", return_value="0" * 64):
            corrupt = verify_coverage(*verification_args)
            require(
                not corrupt["fullAcceptance"] and not corrupt["scopePassed"],
                "Corrupt audio must fail acceptance",
            )
        original_verify_target = client.verify_target
        reads = 0

        def changing_target(level_id, draft_id):
            nonlocal reads
            reads += 1
            target = original_verify_target(level_id, draft_id)
            if reads > 1:
                return {**target, "rowVersion": target["rowVersion"] + 1}
            return target

        with patch.object(client, "verify_target", side_effect=changing_target):
            changed = verify_coverage(*verification_args)
            require(
                not changed["scopePassed"] and not changed["fullAcceptance"],
                "Draft version change must fail acceptance",
            )
        print(
            "REAL CHARACTER COVERAGE PASSED: historical audio, exact links, full/sample gate, corrupt audio rejection"
        )
    print("REAL CHARACTER SMOKE PASSED: metadata, stroke review, resume, links, audio")
