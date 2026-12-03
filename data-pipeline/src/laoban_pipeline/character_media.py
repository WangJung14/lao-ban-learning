"""Stroke uploads reuse the existing durable media lifecycle and review decisions."""

from .character_import import PREFIX, CharacterClient, bind_stage, matches
from .character_stroke import MAX_BYTES, checked_bytes
from .client import uuid_text
from .dataset import PipelineError
from .media.hybrid.checkpoint import canonical, fingerprint
from .media.hybrid.client import MediaClient
from .media.hybrid.review import asset_for_item
from .media.hybrid.upload import upload_item


class CharacterMediaClient(CharacterClient, MediaClient):
    max_media_bytes = MAX_BYTES
    media_type = "STROKE_DATA"
    preview_type = "application/json"

    def character_media(self, ident, revision=None):
        return self.request(
            "GET",
            PREFIX + "/characters/" + uuid_text(ident) + "/media",
            expected=200,
            params={} if revision is None else {"revisionNo": revision},
        )

    def replace_stroke(self, ident, revision, items):
        return self.request(
            "PUT",
            PREFIX + "/characters/" + uuid_text(ident) + "/stroke-data",
            expected=200,
            json={"expectedRevisionNo": revision, "items": items},
        )


def bind_stroke(client, store, plan, manifest, level, draft):
    declarations = {
        hanzi: item["declaration"] for hanzi, item in manifest["items"].items()
    }
    bind_stage(
        client,
        store,
        "stroke",
        plan,
        level,
        draft,
        declarations,
        manifestFingerprint=fingerprint(manifest),
    )
    return declarations


def current_character(client, hanzi, plan):
    row = client.lookup([hanzi]).get(hanzi)
    if not matches(row, hanzi, plan["items"][hanzi]["metadata"]):
        raise PipelineError("Current character differs from reviewed metadata")
    uuid_text(row.get("id"))
    return row


def upload_strokes(client, store, plan, manifest, root, level, draft, retry=False):
    declarations = bind_stroke(client, store, plan, manifest, level, draft)
    for hanzi, declaration in sorted(declarations.items()):
        client.verify_target(level, draft)
        current_character(client, hanzi, plan)
        item = manifest["items"][hanzi]
        decision = plan["items"][hanzi]
        raw = checked_bytes(
            root / item["file"], decision["stroke"], decision["metadata"]["strokeCount"]
        )
        try:
            upload_item(client, store, hanzi, declaration, raw, retry_terminal=retry)
        except PipelineError as exc:
            store.failure(hanzi, str(exc))
            raise
    return store.summary()


def review_queue(client, store):
    result = []
    for row in store.rows():
        hanzi = row["source_id"]
        asset = asset_for_item(client, store, hanzi)
        result.append(
            {
                "sourceId": hanzi,
                "hanzi": hanzi,
                "assetId": asset["id"],
                "sha256": asset["sha256"],
                "rowVersion": asset["rowVersion"],
                "reviewStatus": asset["reviewStatus"],
                "rightsStatus": asset["rightsStatus"],
                "licenseReference": asset["licenseReference"],
            }
        )
    return {"runId": store.require_run(), "items": result}


def approved(asset):
    return (
        asset.get("status") == "READY"
        and asset.get("reviewStatus") == "APPROVED"
        and asset.get("rightsStatus") in {"PENDING", "CLEARED"}
    )


def check_media(view, ident, revision):
    if (
        view.get("id") != ident
        or view.get("revisionNo") != revision
        or not isinstance(view.get("audio"), list)
        or not isinstance(view.get("strokeData"), list)
    ):
        raise PipelineError("Unexpected character media snapshot")


def associate_strokes(client, store, plan, manifest, level, draft):
    bind_stroke(client, store, plan, manifest, level, draft)
    results = {}
    for hanzi in sorted(plan["items"]):
        client.verify_target(level, draft)
        asset = asset_for_item(client, store, hanzi)
        if not approved(asset):
            raise PipelineError("Stroke requires explicit review and nonrestricted rights")
        character = current_character(client, hanzi, plan)
        ident = character["id"]
        revision = character["revisionNo"]
        desired = [{"assetId": asset["id"], "strokeVersion": plan["strokeVersion"]}]
        media = client.character_media(ident)
        check_media(media, ident, revision)
        media["audio"] = sorted(media["audio"], key=canonical)
        for link in media["audio"]:
            existing = client.asset(uuid_text(link.get("assetId")))
            if existing.get("mediaType") != "AUDIO" or not approved(existing):
                raise PipelineError("Existing character audio is not eligible; resolve manually")
        saved = store.association(hanzi)
        if saved is None:
            if media["strokeData"] and media["strokeData"] != desired:
                raise PipelineError("Existing stroke differs; manual resolution required")
            intent = {
                "id": ident,
                "before": revision,
                "audio": media["audio"],
                "noop": media["strokeData"] == desired,
                "stroke": desired,
            }
            store.association_intent(hanzi, intent)
            saved = store.association(hanzi)
        intent, verified = saved
        target = intent["before"] + (not intent["noop"])
        if intent["id"] != ident or intent["stroke"] != desired:
            raise PipelineError("Stroke intent changed")
        if revision == target and media["strokeData"] == desired:
            pass
        elif (
            verified is None
            and revision == intent["before"]
            and not intent["noop"]
            and media["strokeData"] == []
            and media["audio"] == intent["audio"]
        ):
            client.replace_stroke(ident, revision, desired)
            media = client.character_media(ident)
            media["audio"] = sorted(media["audio"], key=canonical)
        else:
            raise PipelineError("Character stroke revision changed; refuse rebase")
        check_media(media, ident, target)
        if media["strokeData"] != desired or media["audio"] != intent["audio"]:
            raise PipelineError("Stroke write or audio preservation not verified")
        after = current_character(client, hanzi, plan)
        if after["id"] != ident or after["revisionNo"] != target:
            raise PipelineError("Character changed after stroke association")
        store.association_verified(hanzi, target)
        results[hanzi] = {"id": ident, "revisionNo": target, "assetId": asset["id"]}
    return {
        "schemaVersion": "character-stroke-result-1",
        "planFingerprint": fingerprint(plan),
        "manifestFingerprint": fingerprint(manifest),
        "items": results,
    }
