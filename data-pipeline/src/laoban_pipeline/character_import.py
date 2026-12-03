"""Explicitly reviewed metadata and resumable API-only character import."""

import unicodedata

from .character_analysis import analyze
from .character_enrichment import enrich
from .characters import HAN
from .client import BackendClient, uuid_text
from .dataset import PipelineError
from .media.hybrid.checkpoint import fingerprint
from .media.hybrid.manifest import ordinary_path
from .media.hybrid.upload import required_text
from .reader import read_json

PREFIX = "/api/v1/admin"
FIELDS = ("traditional", "readings", "strokeCount", "radical", "meaningVi", "notes")


def positive(value):
    return type(value) is int and value > 0


def reviewed_text(value, limit, field):
    text = required_text(value, limit, field)
    if text != unicodedata.normalize("NFC", text):
        raise PipelineError("Review text must be NFC")
    return text


def metadata(row):
    if not isinstance(row, dict) or set(row) != set(FIELDS):
        raise PipelineError("Review must contain all metadata fields")
    result = dict(row)
    for field, limit in (("traditional", 8), ("radical", 16), ("notes", 2000)):
        if row[field] != "":
            reviewed_text(row[field], limit, field)
    if row["traditional"] and not HAN.fullmatch(row["traditional"]):
        raise PipelineError("Traditional form must be one Han character")
    reviewed_text(row["meaningVi"], 1000, "meaningVi")
    if not positive(row["strokeCount"]) or row["strokeCount"] > 64:
        raise PipelineError("Reviewed stroke count must be 1–64")
    readings = row["readings"]
    if not isinstance(readings, list) or not 1 <= len(readings) <= 20:
        raise PipelineError("Reviewed readings required")
    seen = set()
    for reading in readings:
        if not isinstance(reading, dict) or set(reading) != {"pinyin", "meaningVi"}:
            raise PipelineError("Invalid reviewed reading")
        pinyin = reviewed_text(reading["pinyin"], 100, "pinyin").casefold()
        reviewed_text(reading["meaningVi"], 500, "reading meaningVi")
        if pinyin in seen:
            raise PipelineError("Duplicate reviewed reading")
        seen.add(pinyin)
    return result


def prepare_review(input_path, index_path, decisions_path):
    inventory = analyze(ordinary_path(input_path))
    _, index = read_json(ordinary_path(index_path))
    report = enrich(inventory, index)
    _, decisions = read_json(ordinary_path(decisions_path))
    if (
        not isinstance(decisions, dict)
        or decisions.get("schemaVersion") != "character-metadata-review-1"
        or decisions.get("enrichmentFingerprint") != fingerprint(report)
        or not isinstance(decisions.get("items"), list)
        or not decisions["items"]
    ):
        raise PipelineError("Review must bind the exact enrichment snapshot")
    candidates = {item["hanzi"]: item for item in report["characters"]}
    items = {}
    for row in decisions["items"]:
        if not isinstance(row, dict):
            raise PipelineError("Invalid metadata decision")
        hanzi = row.get("hanzi")
        if (
            not isinstance(hanzi, str)
            or hanzi not in candidates
            or hanzi in items
            or row.get("approved") is not True
        ):
            raise PipelineError("Unknown, duplicate or unapproved character")
        reason = reviewed_text(row.get("evidence"), 2000, "review evidence")
        content = metadata(row.get("metadata"))
        expected = row.get("expectedRevisionNo")
        if expected is not None and not positive(expected):
            raise PipelineError("Invalid explicit update revision")
        items[hanzi] = {
            "metadata": content,
            "evidence": reason,
            "expectedRevisionNo": expected,
            "stroke": candidates[hanzi]["sourceEvidence"]["stroke"],
        }
    return {
        "schemaVersion": "character-reviewed-plan-1",
        "preparedChecksum": inventory["preparedChecksum"],
        "sourceChecksum": inventory["sourceChecksum"],
        "enrichmentFingerprint": fingerprint(report),
        "strokeVersion": report["sources"]["strokes"]["version"],
        "items": items,
    }


class CharacterClient(BackendClient):
    def lookup(self, hanzi):
        rows = self.request(
            "GET",
            PREFIX + "/characters/lookup",
            expected=200,
            expect_array=True,
            params=[("hanzi", value) for value in hanzi],
        )
        result = {}
        for row in rows:
            char = row.get("hanzi")
            if char not in hanzi or char in result:
                raise PipelineError("Unexpected character lookup result")
            uuid_text(row.get("id"))
            if not positive(row.get("revisionNo")):
                raise PipelineError("Invalid character revision")
            result[char] = row
        return result

    def character(self, ident, revision=None):
        params = {} if revision is None else {"revisionNo": revision}
        return self.request(
            "GET",
            PREFIX + "/characters/" + uuid_text(ident),
            expected=200,
            params=params,
        )

    def character_media(self, ident, revision=None):
        params = {} if revision is None else {"revisionNo": revision}
        return self.request(
            "GET",
            PREFIX + "/characters/" + uuid_text(ident) + "/media",
            expected=200,
            params=params,
        )

    def create_character(self, hanzi, content):
        return self.request(
            "POST",
            PREFIX + "/characters",
            expected=201,
            json={"hanzi": hanzi, **content},
        )

    def update_character(self, ident, expected, content):
        return self.request(
            "PATCH",
            PREFIX + "/characters/" + uuid_text(ident),
            expected=200,
            json={"expectedRevisionNo": expected, **content},
        )


def matches(row, hanzi, content):
    return (
        isinstance(row, dict)
        and row.get("hanzi") == hanzi
        and positive(row.get("revisionNo"))
        and all(row.get(key) == content[key] for key in FIELDS)
    )


def bind_stage(client, store, stage, plan, level, draft, items, **extra):
    client.verify_target(level, draft)
    identity = {
        "workflow": "character-" + stage + "-1",
        "backend": client.base_url,
        "actorId": uuid_text(client.actor_id),
        "levelId": uuid_text(level),
        "draftId": uuid_text(draft),
        "planFingerprint": fingerprint(plan),
        **extra,
    }
    return store.bind(identity, items)


def import_metadata(client, store, plan, level, draft):
    items = plan["items"]
    bind_stage(client, store, "metadata", plan, level, draft, items)
    results = {}
    for hanzi, decision in sorted(items.items()):
        client.verify_target(level, draft)
        content = decision["metadata"]
        expected = decision["expectedRevisionNo"]
        actual = client.lookup([hanzi]).get(hanzi)
        saved = store.association(hanzi)
        if saved is None:
            if actual is not None and matches(actual, hanzi, content):
                intent = {
                    "id": actual["id"],
                    "before": actual["revisionNo"],
                    "noop": True,
                }
            elif actual is None and expected is None:
                intent = {"id": None, "before": 0, "noop": False}
            elif actual is not None and expected == actual["revisionNo"]:
                intent = {"id": actual["id"], "before": expected, "noop": False}
            else:
                raise PipelineError(
                    "Existing character differs; explicit revision review required"
                )
            store.association_intent(hanzi, intent)
            saved = store.association(hanzi)
        intent, verified = saved
        pinned = store.metadata_identity(hanzi)
        if verified is not None and (
            pinned is None
            or actual is None
            or pinned != (actual.get("id"), actual.get("revisionNo"))
            or verified != pinned[1]
        ):
            raise PipelineError(
                "Verified metadata identity missing or changed; reconcile manually"
            )
        before = intent["before"]
        target = before if intent["noop"] else before + 1
        if (
            actual is not None
            and matches(actual, hanzi, content)
            and actual["revisionNo"] == target
            and intent["id"] in (None, actual["id"])
        ):
            after = actual
        elif verified is not None:
            raise PipelineError("Previously verified character changed")
        elif before == 0 and actual is None:
            after = client.create_character(hanzi, content)
        elif (
            actual is not None
            and actual["id"] == intent["id"]
            and actual["revisionNo"] == before
            and not intent["noop"]
        ):
            media = client.character_media(actual["id"], before)
            if (
                media.get("id") != actual["id"]
                or media.get("revisionNo") != before
                or media.get("audio") != []
                or media.get("strokeData") != []
            ):
                raise PipelineError(
                    "Character already has media; manual update required"
                )
            after = client.update_character(actual["id"], before, content)
        else:
            raise PipelineError("Character changed; refuse automatic rebase")
        ident = uuid_text(after.get("id"))
        confirmed = client.character(ident)
        if (
            not matches(confirmed, hanzi, content)
            or confirmed["id"] != ident
            or confirmed["revisionNo"] != target
            or intent["id"] not in (None, ident)
        ):
            raise PipelineError("Character write not verified")
        store.metadata_verified(hanzi, ident, target)
        results[hanzi] = {"id": ident, "revisionNo": target}
    return {
        "schemaVersion": "character-import-result-1",
        "planFingerprint": fingerprint(plan),
        "items": results,
    }
