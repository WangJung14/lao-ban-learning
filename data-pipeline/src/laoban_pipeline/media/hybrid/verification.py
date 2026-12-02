"""Read-only end-to-end reconciliation of source, metadata, links and bytes."""

import csv
from collections import Counter

from laoban_pipeline.client import ApiError, UncertainRequest
from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.reports import csv_safe, write_json

from .association import eligible, snapshot
from .manifest import SHA256, read_clip
from .review import asset_for_item


def checked_default(client, media):
    defaults = [link for link in media["audio"] if link["isDefault"]]
    if not defaults:
        return None, False
    ident = defaults[0]["assetId"]
    asset = client.asset(ident)
    if asset.get("id") != ident or asset.get("mediaType") != "AUDIO":
        raise PipelineError("Default audio identity mismatch")
    if not eligible(asset):
        return None, False
    digest = asset.get("sha256")
    if not isinstance(digest, str) or not SHA256.fullmatch(digest):
        raise PipelineError("Default audio digest invalid")
    if client.preview_hash(ident, asset.get("sizeBytes")) != digest:
        raise PipelineError("Default audio bytes do not match metadata")
    kind = asset.get("sourceType")
    if kind not in {"NATIVE", "TTS", "MANUAL", "EXTERNAL"}:
        raise PipelineError("Unknown default audio source type")
    return kind, True


def inspect_item(client, store, item, draft, root, authorized):
    ident = item["sourceId"]
    raw = read_clip(root, item["file"], item["sha256"])
    if len(raw) != item["sizeBytes"]:
        raise PipelineError("Local source bytes changed")
    media = snapshot(client, item, draft)
    kind, default_ok = checked_default(client, media)
    result = {
        "sourceId": ident,
        "wordId": item["wordId"],
        "hanzi": item["hanzi"],
        "pinyin": item["pinyin"],
        "sourceType": item["sourceType"],
        "revisionNo": media["revision"],
        "defaultType": kind,
        "defaultVerified": default_ok,
        "assetId": None,
        "reviewStatus": None,
        "rightsStatus": None,
        "linked": False,
        "status": "NOT_AUTHORIZED",
    }
    if ident not in authorized:
        return result
    row = store.item(ident)
    if not row["asset_id"]:
        result["status"] = "UPLOAD_PENDING"
        return result
    asset = asset_for_item(client, store, ident)
    result["assetId"] = asset["id"]
    result["reviewStatus"] = asset["reviewStatus"]
    result["rightsStatus"] = asset["rightsStatus"]
    result["linked"] = any(
        link["assetId"] == asset["id"] for link in media["audio"]
    )
    if not eligible(asset):
        result["status"] = "REVIEW_OR_RIGHTS_PENDING_OR_RESTRICTED"
    elif not result["linked"]:
        result["status"] = "NOT_LINKED"
    elif not default_ok:
        result["status"] = "DEFAULT_NOT_VERIFIED"
    else:
        result["status"] = "VERIFIED"
    # Reject a revision change during the item read; this is not a global snapshot.
    if snapshot(client, item, draft) != media:
        raise PipelineError("Word media changed during verification")
    return result


def verify(client, store, plan, authorized, root, output):
    client.verify_target(plan["levelId"], plan["draftId"])
    results = []
    for number, item in enumerate(plan["items"], 1):
        ident = item["sourceId"]
        try:
            result = inspect_item(
                client, store, item, plan["draftId"], root, authorized
            )
        except UncertainRequest:
            raise
        except ApiError as exc:
            if exc.status in {401, 403, 429} or exc.status >= 500:
                raise
            result = {
                "sourceId": ident,
                "wordId": item["wordId"],
                "status": "CONFLICT",
                "reason": f"Backend HTTP {exc.status}",
            }
        except (PipelineError, OSError) as exc:
            result = {
                "sourceId": ident,
                "wordId": item["wordId"],
                "status": "CONFLICT",
                "reason": (
                    str(exc)
                    if isinstance(exc, PipelineError)
                    else "Local file unavailable"
                ),
            }
        results.append(result)
        if number % 25 == 0 or number == len(plan["items"]):
            print(f"Verified reads: {number}/{len(plan['items'])}", flush=True)
    coverage = client.coverage(plan["levelId"], plan["draftId"])
    client.verify_target(plan["levelId"], plan["draftId"])
    fields = (
        "totalWords",
        "wordsWithAudio",
        "wordsWithDefaultAudio",
        "wordsWithNativeDefault",
        "wordsWithTtsDefault",
        "wordsWithImages",
        "totalLinkedCharacters",
        "charactersWithStroke",
        "charactersWithAudio",
    )
    if (
        coverage.get("levelId") != plan["levelId"]
        or coverage.get("draftId") != plan["draftId"]
        or any(
            type(coverage.get(key)) is not int or coverage[key] < 0 for key in fields
        )
    ):
        raise PipelineError("Invalid backend coverage response")
    defaults = Counter(
        row["defaultType"] for row in results if row.get("defaultVerified")
    )
    counts = Counter(row["status"] for row in results)
    verified = counts["VERIFIED"]
    full_scope = len(authorized) == len(plan["items"])
    backend_agrees = (
        coverage["totalWords"] == len(plan["items"])
        and coverage["wordsWithDefaultAudio"] == sum(defaults.values())
        and coverage["wordsWithNativeDefault"] == defaults["NATIVE"]
        and coverage["wordsWithTtsDefault"] == defaults["TTS"]
    )
    report = {
        "schemaVersion": "hybrid-verification-1",
        "runId": store.require_run(),
        "levelId": plan["levelId"],
        "draftId": plan["draftId"],
        "totalMapped": len(results),
        "authorized": len(authorized),
        "verifiedAuthorized": verified,
        "statusCounts": dict(counts),
        "verifiedDefaultCounts": dict(defaults),
        "backendCoverage": coverage,
        "backendCoverageMatchesMappedScope": backend_agrees,
        "scopePassed": verified == len(authorized)
        and (not full_scope or backend_agrees),
        "fullAcceptance": full_scope and verified == len(results) and backend_agrees,
        "snapshotWarning": (
            "Read-only per-item checks; not a global database transaction."
        ),
        "items": results,
    }
    write_json(output / "coverage.json", report)
    failures = [row for row in results if row["status"] != "VERIFIED"]
    with (output / "failures.csv").open(
        "x", encoding="utf-8-sig", newline=""
    ) as stream:
        writer = csv.DictWriter(
            stream,
            fieldnames=["sourceId", "wordId", "status", "reason"],
            extrasaction="ignore",
        )
        writer.writeheader()
        writer.writerows(
            {key: csv_safe(value) for key, value in row.items()} for row in failures
        )
    print(f"Verified authorized: {verified}/{len(authorized)}")
    print(f"Full mapped acceptance: {report['fullAcceptance']}")
    return report
