"""Explicit operator decisions; neither storage permission nor decode approves media."""

import csv
import json
from pathlib import Path

from laoban_pipeline.client import uuid_text
from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.reader import read_json
from laoban_pipeline.reports import csv_safe, write_json

from .manifest import ordinary_path
from .upload import required_text, verify_asset

DECISIONS = {
    "review": ("APPROVED", "REJECTED"),
    "rights": ("CLEARED", "RESTRICTED"),
}


def asset_for_item(client, store, ident):
    row = store.item(ident)
    if not row["asset_id"] or row["status"] != "ASSET_CREATED":
        raise PipelineError("Upload and verify asset before review")
    declaration = json.loads(row["declaration"])
    return verify_asset(client, uuid_text(row["asset_id"]), declaration)


def review_export(client, store, plan, output):
    rows = []
    items = {item["sourceId"]: item for item in plan["items"]}
    for saved in store.rows():
        ident = saved["source_id"]
        asset = asset_for_item(client, store, ident)
        item = items[ident]
        rows.append(
            {
                "sourceId": ident,
                "hanzi": item["hanzi"],
                "pinyin": item["pinyin"],
                "file": item["file"],
                "assetId": asset["id"],
                "sha256": asset["sha256"],
                "sourceType": asset["sourceType"],
                "provider": asset["provider"],
                "licenseReference": asset["licenseReference"],
                "rowVersion": asset["rowVersion"],
                "reviewStatus": asset["reviewStatus"],
                "rightsStatus": asset["rightsStatus"],
            }
        )
    write_json(
        output / "review-queue.json",
        {"runId": store.require_run(), "items": rows},
    )
    with (output / "review-queue.csv").open(
        "x", encoding="utf-8-sig", newline=""
    ) as stream:
        writer = csv.DictWriter(stream, fieldnames=list(rows[0]))
        writer.writeheader()
        writer.writerows(
            {key: csv_safe(value) for key, value in row.items()} for row in rows
        )
    print(f"Review queue: {len(rows)} assets. No decisions sent.")


def load_decisions(store, path: Path):
    _, document = read_json(ordinary_path(path))
    if (
        not isinstance(document, dict)
        or document.get("schemaVersion") != "hybrid-review-decisions-1"
        or document.get("runId") != store.require_run()
        or not isinstance(document.get("items"), list)
        or not document["items"]
    ):
        raise PipelineError("Invalid review decision document or run ID")
    rows = []
    seen = set()
    for raw in document["items"]:
        if not isinstance(raw, dict):
            raise PipelineError("Invalid decision row")
        ident = raw.get("sourceId")
        slot = raw.get("slot")
        if (
            not isinstance(ident, str)
            or not isinstance(slot, str)
            or slot not in DECISIONS
            or raw.get("decision") not in DECISIONS[slot]
            or (ident, slot) in seen
        ):
            raise PipelineError("Invalid or duplicate decision")
        row = store.item(ident)
        declaration = json.loads(row["declaration"])
        if (
            row["status"] != "ASSET_CREATED"
            or not row["asset_id"]
            or raw.get("assetId") != row["asset_id"]
            or raw.get("sha256") != declaration["sha256"]
        ):
            raise PipelineError("Decision does not match verified asset")
        version = raw.get("expectedRowVersion")
        if type(version) is not int or version < 1:
            raise PipelineError("Expected asset rowVersion must be positive")
        reason = required_text(raw.get("reason"), 500, "review reason")
        evidence = required_text(raw.get("evidence"), 500, "review evidence")
        reason = required_text(
            f"{reason} | Evidence: {evidence}",
            500,
            "combined review reason and evidence",
        )
        rows.append(
            {
                "sourceId": ident,
                "assetId": row["asset_id"],
                "sha256": declaration["sha256"],
                "slot": slot,
                "decision": raw["decision"],
                "expectedRowVersion": version,
                "reason": reason,
            }
        )
        seen.add((ident, slot))
    return rows


def decision_matches(asset, decision, actor):
    slot = decision["slot"]
    return (
        asset.get(slot + "Status") == decision["decision"]
        and asset.get(slot + "Reason") == decision["reason"]
        and asset.get("reviewedBy" if slot == "review" else "rightsBy") == actor
    )


def apply_decision(client, store, decision):
    ident = decision["sourceId"]
    asset = asset_for_item(client, store, ident)
    version = decision["expectedRowVersion"]
    actual_version = asset.get("rowVersion")
    if type(actual_version) is not int:
        raise PipelineError("Invalid asset rowVersion")
    key, applied = store.decision_intent(ident, decision)
    if applied:
        if actual_version < version + 1 or not decision_matches(
            asset, decision, client.actor_id
        ):
            raise PipelineError("Previously applied decision has since changed")
        return
    # Reconcile a lost response only when version, actor, decision and reason agree.
    if actual_version == version + 1 and decision_matches(
        asset, decision, client.actor_id
    ):
        store.decision_applied(key)
        return
    if actual_version != version:
        raise PipelineError("Stale review decision; export a fresh queue")
    client.decide(
        decision["assetId"],
        decision["slot"],
        {
            "decision": decision["decision"],
            "reason": decision["reason"],
            "expectedRowVersion": version,
        },
    )
    after = asset_for_item(client, store, ident)
    if after.get("rowVersion") != version + 1 or not decision_matches(
        after, decision, client.actor_id
    ):
        raise PipelineError("Review decision not verified; inspect current asset")
    store.decision_applied(key)


def review_apply(client, store, plan, path, *, report_path=None):
    result = {
        "total": None,
        "decisionsVerified": 0,
        "notAttempted": None,
        "completed": False,
        "items": [],
    }
    active = None
    try:
        rows = load_decisions(store, path)
        result["total"] = result["notAttempted"] = len(rows)
        for number, decision in enumerate(rows, 1):
            ident = decision["sourceId"]
            active = {"sourceId": ident, "slot": decision["slot"]}
            result["notAttempted"] -= 1
            client.verify_target(plan["levelId"], plan["draftId"])
            apply_decision(client, store, decision)
            if (store.item(ident)["error"] or "").startswith("Review: "):
                store.clear_failure(ident)
            result["items"].append({**active, "status": "VERIFIED"})
            result["decisionsVerified"] += 1
            active = None
            print(f"Decision {number}/{len(rows)}: verified", flush=True)
        result["completed"] = True
        return result
    except (PipelineError, KeyboardInterrupt, OSError) as exc:
        reason = str(exc) if isinstance(exc, PipelineError) else type(exc).__name__
        result["error"] = reason
        if active is not None:
            result["items"].append({**active, "status": "UNVERIFIED", "error": reason})
            store.failure(active["sourceId"], f"Review: {reason}")
        raise
    finally:
        if report_path is not None:
            write_json(report_path, result)
