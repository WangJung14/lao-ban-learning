"""Link reviewed contextual readings to immutable, stroke-bearing revisions."""

from .character_import import PREFIX, bind_stage, positive, reviewed_text
from .character_media import approved, check_media, current_character
from .characters import HAN
from .client import uuid_text
from .dataset import PipelineError
from .media.hybrid.association import require_existing_eligible, snapshot
from .media.hybrid.checkpoint import fingerprint
from .media.hybrid.manifest import checksum, ordinary_path
from .media.hybrid.reconciliation import reconcile
from .media.hybrid.upload import verify_asset
from .payloads import parse_prepared
from .reader import read_json


def vocabulary_validation(prepared, plan):
    raw, document = read_json(ordinary_path(prepared))
    source, records, _ = parse_prepared(document)
    if checksum(raw) != plan["preparedChecksum"] or source != plan["sourceChecksum"]:
        raise PipelineError("Prepared vocabulary changed after review")
    return {
        "valid": True,
        "preparedChecksum": checksum(raw),
        "sourceChecksum": source,
        "manifestChecksum": fingerprint(plan),
        "idMode": "raw",
        "totalVocabulary": len(records),
        "items": [
            {
                "sourceId": row.source_id,
                "sourceRow": row.source_row,
                "hanzi": row.hanzi,
                "pinyin": row.pinyin,
            }
            for row in records
        ],
    }


def contextual_decisions(validation, plan, path):
    _, document = read_json(ordinary_path(path))
    if (
        not isinstance(document, dict)
        or document.get("schemaVersion") != "character-context-review-1"
        or document.get("planFingerprint") != fingerprint(plan)
        or not isinstance(document.get("items"), list)
        or not document["items"]
    ):
        raise PipelineError("Context review must bind approved character plan")
    vocabulary = {row["sourceId"]: row for row in validation["items"]}
    result = {}
    for row in document["items"]:
        if not isinstance(row, dict):
            raise PipelineError("Invalid contextual decision")
        source_id = row.get("sourceId")
        if (
            not isinstance(source_id, str)
            or source_id not in vocabulary
            or source_id in result
            or row.get("approved") is not True
            or not isinstance(row.get("readings"), list)
        ):
            raise PipelineError("Invalid or duplicate contextual decision")
        word = vocabulary[source_id]
        expected = {
            i: char for i, char in enumerate(word["hanzi"]) if HAN.fullmatch(char)
        }
        if (
            not expected
            or row.get("hanzi") != word["hanzi"]
            or row.get("pinyin") != word["pinyin"]
        ):
            raise PipelineError("Context review word identity changed")
        readings = {}
        for reading in row["readings"]:
            if not isinstance(reading, dict):
                raise PipelineError("Invalid contextual reading")
            position = reading.get("position")
            if (
                type(position) is not int
                or position not in expected
                or position in readings
            ):
                raise PipelineError("Invalid or duplicate Han position")
            char = expected[position]
            if char not in plan["items"] or reading.get("hanzi") != char:
                raise PipelineError("Context reading does not match reviewed Han")
            value = reviewed_text(reading.get("reading"), 100, "contextual reading")
            candidates = plan["items"][char]["metadata"]["readings"]
            if value not in {entry["pinyin"] for entry in candidates}:
                raise PipelineError("Context reading absent from reviewed metadata")
            evidence = reviewed_text(reading.get("evidence"), 2000, "context evidence")
            readings[position] = {
                "position": position,
                "hanzi": char,
                "reading": value,
                "evidence": evidence,
            }
        if set(readings) != set(expected):
            raise PipelineError(
                "Every Han position requires an explicit reviewed reading"
            )
        result[source_id] = [readings[i] for i in sorted(readings)]
    return result


def stroke_revisions(client, plan, manifest, stroke_result):
    if (
        not isinstance(stroke_result, dict)
        or stroke_result.get("schemaVersion") != "character-stroke-result-1"
        or stroke_result.get("planFingerprint") != fingerprint(plan)
        or stroke_result.get("manifestFingerprint") != fingerprint(manifest)
        or not isinstance(stroke_result.get("items"), dict)
        or set(stroke_result["items"]) != set(plan["items"])
    ):
        raise PipelineError("Stroke result must cover the exact reviewed scope")
    result = {}
    for hanzi, saved in stroke_result["items"].items():
        row = current_character(client, hanzi, plan)
        ident = uuid_text(saved.get("id"))
        rev = saved.get("revisionNo")
        asset_id = uuid_text(saved.get("assetId"))
        if not positive(rev) or row["id"] != ident or row["revisionNo"] != rev:
            raise PipelineError("Stroke-bearing character revision changed")
        asset = verify_asset(client, asset_id, manifest["items"][hanzi]["declaration"])
        if not approved(asset):
            raise PipelineError("Stroke asset is no longer eligible")
        media = client.character_media(ident)
        check_media(media, ident, rev)
        if media["strokeData"] != [
            {"assetId": asset_id, "strokeVersion": plan["strokeVersion"]}
        ]:
            raise PipelineError("Expected stroke asset is not linked")
        result[hanzi] = {"id": ident, "revisionNo": rev, "assetId": asset_id}
    return result


def word_links(word):
    rows = word.get("characters")
    if not isinstance(rows, list) or any(not isinstance(row, dict) for row in rows):
        raise PipelineError("Invalid word character links")
    return sorted(rows, key=lambda row: row["position"])


def link_word(client, store, item, desired, draft):
    source_id = item["sourceId"]
    word_id = item["wordId"]
    before = snapshot(client, item, draft)
    word = client.word(word_id, draft)
    if word.get("revisionNo") != before["revision"]:
        raise PipelineError("Word changed during snapshot")
    existing = word_links(word)
    saved = store.association(source_id)
    if saved is None:
        require_existing_eligible(client, before)
        if existing and existing != desired:
            raise PipelineError(
                "Existing character links differ; manual resolution required"
            )
        intent = {
            "wordId": word_id,
            "before": before,
            "links": desired,
            "noop": existing == desired,
        }
        store.association_intent(source_id, intent)
        saved = store.association(source_id)
    intent, verified = saved
    target = intent["before"]["revision"] + (not intent["noop"])
    if intent["wordId"] != word_id or intent["links"] != desired:
        raise PipelineError("Word link intent changed")
    if before["revision"] == target and existing == desired:
        pass
    elif (
        verified is None
        and not intent["noop"]
        and before == intent["before"]
        and not existing
    ):
        require_existing_eligible(client, before)
        request = [
            {
                "characterId": link["characterId"],
                "expectedCharacterRevisionNo": link["characterRevisionNo"],
                "position": link["position"],
                "reading": link["reading"],
            }
            for link in desired
        ]
        client.request(
            "PUT",
            PREFIX + "/words/" + word_id + "/characters",
            expected=200,
            json={
                "draftId": draft,
                "expectedRevisionNo": before["revision"],
                "characters": request,
            },
        )
        before = snapshot(client, item, draft)
        word = client.word(word_id, draft)
        existing = word_links(word)
    else:
        raise PipelineError("Concurrent word revision change; refuse automatic rebase")
    if (
        before["revision"] != target
        or word.get("revisionNo") != target
        or existing != desired
        or before["audio"] != intent["before"]["audio"]
        or before["images"] != intent["before"]["images"]
    ):
        raise PipelineError("Word links or existing media preservation not verified")
    require_existing_eligible(client, before)
    store.association_verified(source_id, target)
    return {"wordId": word_id, "revisionNo": target, "links": len(desired)}


def associate_words(
    client,
    store,
    plan,
    manifest,
    stroke_result,
    prepared,
    mappings,
    source,
    level,
    draft,
    decisions,
):
    validation = vocabulary_validation(prepared, plan)
    readings = contextual_decisions(validation, plan, decisions)
    reconciled = reconcile(client, validation, mappings, source, level, draft)
    if reconciled.get("valid") is not True:
        raise PipelineError("Authoritative source mapping reconciliation failed")
    pinned = stroke_revisions(client, plan, manifest, stroke_result)
    words = {item["sourceId"]: item for item in reconciled["items"]}
    items = {}
    for source_id, rows in readings.items():
        items[source_id] = {
            "wordId": words[source_id]["wordId"],
            "links": [
                {
                    "characterId": pinned[row["hanzi"]]["id"],
                    "characterRevisionNo": pinned[row["hanzi"]]["revisionNo"],
                    "position": row["position"],
                    "reading": row["reading"],
                }
                for row in rows
            ],
        }
    bind_stage(
        client,
        store,
        "word-links",
        plan,
        level,
        draft,
        items,
        mappingChecksum=reconciled["mappingChecksum"],
        sourceName=source,
        strokeFingerprint=fingerprint(stroke_result),
        contextFingerprint=fingerprint(readings),
    )
    results = {}
    for source_id, item in sorted(items.items()):
        client.verify_target(level, draft)
        results[source_id] = link_word(
            client, store, words[source_id], item["links"], draft
        )
    return {
        "schemaVersion": "character-word-link-result-1",
        "planFingerprint": fingerprint(plan),
        "items": results,
        "wordsVerified": len(results),
        "linksVerified": sum(item["links"] for item in results.values()),
        "totalVocabulary": validation["totalVocabulary"],
    }
