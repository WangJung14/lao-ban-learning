"""Real API integration using generated sine clips and disposable CI state only."""

import json
import subprocess
from unittest.mock import patch
from uuid import uuid4

from laoban_pipeline.client import UncertainRequest
from laoban_pipeline.media.hybrid.association import associate
from laoban_pipeline.media.hybrid.checkpoint import HybridCheckpoint
from laoban_pipeline.media.hybrid.manifest import checksum, inspect_manifest
from laoban_pipeline.media.hybrid.reconciliation import reconcile
from laoban_pipeline.media.hybrid.review import review_apply, review_export
from laoban_pipeline.media.hybrid.upload import batch_upload, declarations
from laoban_pipeline.media.hybrid.verification import verify
from laoban_pipeline.payloads import load_prepared
from laoban_pipeline.reports import write_json


def require(condition, message):
    if not condition:
        raise AssertionError(message)


def generate_clip(folder, frequency):
    pending = folder / "fixture.mp3"
    subprocess.run(
        [
            "ffmpeg",
            "-v",
            "error",
            "-f",
            "lavfi",
            "-i",
            f"sine=frequency={frequency}:duration=0.4",
            str(pending),
        ],
        check=True,
        capture_output=True,
        timeout=30,
    )
    raw = pending.read_bytes()
    digest = checksum(raw)
    pending.rename(folder / f"{digest}.mp3")
    return raw, digest


def hybrid_smoke(client, root, prepared, mappings, level, draft):
    folder = root / "hybrid-fixtures"
    clips = folder / "clips"
    clips.mkdir(parents=True)
    _, records, _ = load_prepared(prepared)
    rows = []
    permissions = []
    for index, record in enumerate(records):
        _, digest = generate_clip(clips, 400 + index * 100)
        # Mock provider evidence: these are generated test tones, not real speech.
        selected = {"provider": "AUDIO_CMN", "blob": f"{index:040x}"}
        rows.append(
            {
                "request": {
                    "id": record.source_id,
                    "hanzi": record.hanzi,
                    "pinyin": record.pinyin,
                },
                "downloadStatus": "DOWNLOADED",
                "audioSourceType": "NATIVE",
                "selected": selected,
                "sourceMetadata": {"synthetic": True},
                "file": f"clips/{digest}.mp3",
                "sha256": digest,
            }
        )
        permissions.append(
            {
                "sourceId": record.source_id,
                "sha256": digest,
                "allowStorage": True,
                "licenseReference": "internal-synthetic-fixture",
                "evidence": "Generated sine tone for disposable CI only",
            }
        )
    manifest = folder / "manifest.json"
    write_json(
        manifest,
        {
            "schemaVersion": "native-audio-merged-1",
            "publicationApproved": False,
            "items": rows,
        },
    )
    validation = inspect_manifest(prepared, manifest, "raw")
    require(validation["valid"], "Synthetic manifest validation failed")
    plan = reconcile(client, validation, mappings, "synthetic-ci", level, draft)
    require(plan["valid"], "Synthetic reconciliation failed")
    authorization = root / "synthetic-storage.json"
    write_json(
        authorization,
        {
            "schemaVersion": "hybrid-storage-authorization-1",
            "manifestChecksum": validation["manifestChecksum"],
            "items": permissions,
        },
    )
    authorized = declarations(plan, authorization)
    state = root / "hybrid.sqlite"
    # Server completes, then client loses response. The original key survives.
    complete = client.complete

    def lost_response(upload_id):
        complete(upload_id)
        raise UncertainRequest("Synthetic lost completion response")

    with HybridCheckpoint(state) as store:
        with patch.object(client, "complete", side_effect=lost_response):
            try:
                batch_upload(client, store, plan, authorized, folder)
            except UncertainRequest:
                pass
            else:
                raise AssertionError("Expected simulated lost response")
    with HybridCheckpoint(state) as store:
        report = batch_upload(client, store, plan, authorized, folder)
        require(
            report["verifiedAssets"] == len(rows), "Resume did not verify all assets"
        )
        ids = [row["asset_id"] for row in store.rows()]
        require(len(set(ids)) == len(rows), "Duplicate fixture asset IDs")
        queue = root / "hybrid-review-queue"
        queue.mkdir()
        review_export(client, store, plan, queue)
        review_rows = json.loads(
            (queue / "review-queue.json").read_text(encoding="utf-8")
        )["items"]
        decisions = []
        for row in review_rows:
            require(
                row["reviewStatus"] == "PENDING_REVIEW"
                and row["rightsStatus"] == "PENDING",
                "New asset must be pending",
            )
            for offset, slot, decision in (
                (0, "review", "APPROVED"),
                (1, "rights", "CLEARED"),
            ):
                decisions.append(
                    {
                        "sourceId": row["sourceId"],
                        "assetId": row["assetId"],
                        "sha256": row["sha256"],
                        "slot": slot,
                        "decision": decision,
                        "expectedRowVersion": row["rowVersion"] + offset,
                        "reason": "Synthetic CI fixture only",
                        "evidence": "Locally generated tone; not pronunciation",
                    }
                )
        decision_file = root / "synthetic-decisions.json"
        write_json(
            decision_file,
            {
                "schemaVersion": "hybrid-review-decisions-1",
                "runId": store.require_run(),
                "items": decisions,
            },
        )
        # One existing manually selected recording tests full-slot preservation.
        first = plan["items"][0]
        raw, digest = generate_clip(clips, 900)
        manual = {
            "format": "MP3",
            "sizeBytes": len(raw),
            "sha256": digest,
            "sourceType": "MANUAL",
            "provider": "SYNTHETIC_CI",
            "sourceReference": "fixture",
            "licenseReference": "internal-synthetic-fixture",
            "provenance": {"synthetic": True},
        }
        upload_id = client.initialize(manual, str(uuid4()))["id"]
        client.stage(upload_id, raw)
        manual_id = client.complete(upload_id)["assetId"]
        client.decide(
            manual_id,
            "review",
            {
                "decision": "APPROVED",
                "reason": "Synthetic fixture",
                "expectedRowVersion": 1,
            },
        )
        client.decide(
            manual_id,
            "rights",
            {
                "decision": "CLEARED",
                "reason": "Synthetic fixture",
                "expectedRowVersion": 2,
            },
        )
        current = client.word_media(first["wordId"], draft)
        client.replace_audio(
            first["wordId"],
            draft,
            current["revisionNo"],
            [
                {
                    "assetId": manual_id,
                    "reading": first["pinyin"],
                    "locale": "cmn",
                    "isDefault": True,
                }
            ],
        )
        blocked = associate(client, store, plan)
        require(blocked["verified"] == 0, "Pending rights bypassed")
        review_apply(client, store, plan, decision_file)
        review_apply(client, store, plan, decision_file)
        result = associate(client, store, plan)
        require(result["verified"] == len(rows), "Association failed")
        revisions = {
            item["wordId"]: client.word_media(item["wordId"], draft)["revisionNo"]
            for item in plan["items"]
        }
        batch_upload(client, store, plan, authorized, folder)
        associate(client, store, plan)
        require(
            ids == [row["asset_id"] for row in store.rows()],
            "Replay changed asset identities",
        )
        require(
            all(
                client.word_media(word, draft)["revisionNo"] == revision
                for word, revision in revisions.items()
            ),
            "Replay created a new revision",
        )
        linked = client.word_media(first["wordId"], draft)["audio"]
        require(
            any(link["assetId"] == manual_id and link["isDefault"] for link in linked),
            "Manual default was overwritten",
        )
        output = root / "hybrid-verify"
        output.mkdir()
        final = verify(client, store, plan, authorized, folder, output)
        require(final["fullAcceptance"], "Physical coverage verification failed")
    print("REAL HYBRID SMOKE PASSED: resume, explicit review, safe association, replay")
