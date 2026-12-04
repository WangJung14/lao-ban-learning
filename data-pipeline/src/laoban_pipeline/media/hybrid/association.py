"""Safe, optimistic full-slot replacement with a durable write intent."""

from laoban_pipeline.client import uuid_text
from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.reports import write_json

from .checkpoint import canonical
from .review import asset_for_item


def eligible(asset):
    return (
        asset.get("status") == "READY"
        and asset.get("reviewStatus") == "APPROVED"
        and asset.get("rightsStatus") in {"PENDING", "CLEARED"}
    )


def snapshot(client, item, draft, *, word=None):
    if word is None:
        word = client.word(item["wordId"], draft)
    media = client.word_media(item["wordId"], draft)
    revision = word.get("revisionNo")
    if (
        word.get("id") != item["wordId"]
        or word.get("draftId") != draft
        or word.get("hanzi") != item["hanzi"]
        or word.get("pinyin") != item["pinyin"]
        or type(revision) is not int
        or revision < 1
        or media.get("id") != item["wordId"]
        or media.get("revisionNo") != revision
    ):
        raise PipelineError("Word identity, reading or revision changed")
    audio = media.get("audio")
    images = media.get("images")
    if not isinstance(audio, list) or not isinstance(images, list):
        raise PipelineError("Invalid media snapshot")
    if len(audio) > 100 or len(images) > 100:
        raise PipelineError("Media snapshot exceeds slot limit")
    normalized = []
    seen = set()
    defaults = 0
    for link in audio:
        if not isinstance(link, dict):
            raise PipelineError("Invalid audio link")
        ident = uuid_text(link.get("assetId"))
        if (
            ident in seen
            or link.get("reading") != item["pinyin"]
            or not isinstance(link.get("locale"), str)
            or not link["locale"]
            or type(link.get("isDefault")) is not bool
        ):
            raise PipelineError("Invalid or conflicting existing audio link")
        seen.add(ident)
        defaults += link["isDefault"]
        normalized.append(
            {
                "assetId": ident,
                "reading": link["reading"],
                "locale": link["locale"],
                "isDefault": link["isDefault"],
            }
        )
    if defaults > 1:
        raise PipelineError("Multiple default recordings")
    for image in images:
        if not isinstance(image, dict):
            raise PipelineError("Invalid image link")
        uuid_text(image.get("assetId"))
    return {
        "revision": revision,
        "audio": sorted(normalized, key=lambda row: row["assetId"]),
        "images": sorted(images, key=canonical),
    }


def require_existing_eligible(client, media):
    # Backend copies only eligible image links. Refuse silent deletion of any
    # existing link, even a revoked one; operator must resolve that explicitly.
    for slot, kind in (("audio", "AUDIO"), ("images", "IMAGE")):
        for link in media[slot]:
            ident = link["assetId"]
            asset = client.asset(ident)
            if (
                asset.get("id") != ident
                or asset.get("mediaType") != kind
                or not eligible(asset)
            ):
                raise PipelineError(
                    "Existing media is ineligible; operator resolution required"
                )


def desired_audio(before, incoming, reading):
    audio = [dict(link) for link in before]
    present = next((link for link in audio if link["assetId"] == incoming), None)
    # Ownership of an existing default cannot be reliably proven by asset
    # provenance. Preserve every existing default, including TTS.
    has_default = any(link["isDefault"] for link in audio)
    if present is not None:
        if not has_default:
            present["isDefault"] = True
    else:
        if len(audio) >= 100:
            raise PipelineError("Audio slot is full")
        audio.append(
            {
                "assetId": incoming,
                "reading": reading,
                "locale": "cmn",
                "isDefault": not has_default,
            }
        )
    return sorted(audio, key=lambda link: link["assetId"])


def matches(media, intent):
    return media["audio"] == intent["desired"] and media["images"] == intent["images"]


def associate_item(client, store, item, draft):
    ident = item["sourceId"]
    incoming = asset_for_item(client, store, ident)
    if not eligible(incoming):
        return "PENDING_OR_RESTRICTED"
    current = snapshot(client, item, draft)
    saved = store.association(ident)
    if saved is None:
        require_existing_eligible(client, current)
        desired = desired_audio(current["audio"], incoming["id"], item["pinyin"])
        intent = {
            "wordId": item["wordId"],
            "draftId": draft,
            "assetId": incoming["id"],
            "baseRevision": current["revision"],
            "before": current["audio"],
            "images": current["images"],
            "desired": desired,
        }
        store.association_intent(ident, intent)
        verified = None
    else:
        intent, verified = saved
        if (
            intent["wordId"] != item["wordId"]
            or intent["draftId"] != draft
            or intent["assetId"] != incoming["id"]
        ):
            raise PipelineError("Association scope changed")
    if matches(current, intent):
        require_existing_eligible(client, current)
        store.association_verified(ident, current["revision"])
        return "VERIFIED"
    if verified is not None:
        raise PipelineError("Previously verified association changed; do not overwrite")
    if (
        current["revision"] != intent["baseRevision"]
        or current["audio"] != intent["before"]
        or current["images"] != intent["images"]
    ):
        raise PipelineError(
            "Concurrent revision change; operator reconciliation required"
        )
    require_existing_eligible(client, current)
    # Intent already committed to SQLite; an uncertain PUT is never replayed
    # without reading and comparing the current revision on the next command.
    client.replace_audio(
        item["wordId"], draft, intent["baseRevision"], intent["desired"]
    )
    after = snapshot(client, item, draft)
    if after["revision"] <= intent["baseRevision"] or not matches(after, intent):
        raise PipelineError("Association response not verified")
    require_existing_eligible(client, after)
    store.association_verified(ident, after["revision"])
    return "VERIFIED"


def associate(client, store, plan, *, report_path=None):
    items = {item["sourceId"]: item for item in plan["items"]}
    rows = store.rows()
    result = {
        "items": [],
        "verified": 0,
        "total": len(rows),
        "notAttempted": len(rows),
        "completed": False,
    }
    active = None
    try:
        for number, row in enumerate(rows, 1):
            active = row["source_id"]
            result["notAttempted"] -= 1
            client.verify_target(plan["levelId"], plan["draftId"])
            status = associate_item(client, store, items[active], plan["draftId"])
            if status == "VERIFIED":
                store.clear_failure(active)
                result["verified"] += 1
            result["items"].append({"sourceId": active, "status": status})
            active = None
            print(f"Association {number}/{len(rows)}: {status}", flush=True)
        result["completed"] = True
        return result
    except (PipelineError, KeyboardInterrupt, OSError) as exc:
        reason = str(exc) if isinstance(exc, PipelineError) else type(exc).__name__
        result["error"] = reason
        if active is not None:
            result["items"].append(
                {"sourceId": active, "status": "UNVERIFIED", "error": reason}
            )
            store.failure(active, reason)
        raise
    finally:
        if report_path is not None:
            write_json(report_path, result)
