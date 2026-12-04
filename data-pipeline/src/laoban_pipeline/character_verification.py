"""Independent, read-only reconciliation of Task 07 against live and historical APIs."""

from collections import Counter
from time import perf_counter

from .character_import import PREFIX, matches, positive
from .character_links import contextual_decisions, vocabulary_validation, word_links
from .character_media import approved, check_media
from .characters import HAN
from .client import ApiError, UncertainRequest, uuid_text
from .dataset import PipelineError
from .media.hybrid.association import require_existing_eligible, snapshot
from .media.hybrid.checkpoint import canonical, fingerprint
from .media.hybrid.manifest import SHA256, checksum, ordinary_path
from .media.hybrid.reconciliation import reconcile
from .media.hybrid.upload import verify_asset
from .reader import read_json

COVERAGE_FIELDS = (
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


def task06_baseline(report, reconciled):
    """Require the original successful full-scope hybrid verification report."""
    words = {row["sourceId"]: row for row in reconciled["items"]}
    if (
        not isinstance(report, dict)
        or report.get("schemaVersion") != "hybrid-verification-1"
        or report.get("fullAcceptance") is not True
        or report.get("scopePassed") is not True
        or report.get("backendCoverageMatchesMappedScope") is not True
        or report.get("levelId") != reconciled["levelId"]
        or report.get("draftId") != reconciled["draftId"]
        or any(
            type(report.get(key)) is not int or report[key] != len(words)
            for key in ("totalMapped", "authorized", "verifiedAuthorized")
        )
        or not isinstance(report.get("items"), list)
        or len(report["items"]) != len(words)
    ):
        raise PipelineError(
            "Task 06 report must be successful and cover the same draft"
        )
    uuid_text(report.get("runId"))
    baseline = {}
    for row in report["items"]:
        if not isinstance(row, dict):
            raise PipelineError("Invalid Task 06 baseline row")
        ident = row.get("sourceId")
        if not isinstance(ident, str) or ident not in words or ident in baseline:
            raise PipelineError("Unexpected or duplicate Task 06 source ID")
        item = words[ident]
        if (
            any(row.get(key) != item[key] for key in ("wordId", "hanzi", "pinyin"))
            or row.get("status") != "VERIFIED"
            or row.get("linked") is not True
            or row.get("defaultVerified") is not True
            or row.get("reviewStatus") != "APPROVED"
            or row.get("rightsStatus") not in {"PENDING", "CLEARED"}
            or row.get("sourceType") not in {"NATIVE", "TTS"}
            or row.get("defaultType") not in {"NATIVE", "TTS", "MANUAL", "EXTERNAL"}
            or not positive(row.get("revisionNo"))
            or row["revisionNo"] < item["originalRevisionNo"]
            or row["revisionNo"] > item["observedRevisionNo"]
        ):
            raise PipelineError("Task 06 baseline does not match imported vocabulary")
        uuid_text(row.get("assetId"))
        baseline[ident] = row
    return baseline


def historical_media(client, item, draft, revision):
    media = client.request(
        "GET",
        PREFIX + "/words/" + item["wordId"] + "/media",
        expected=200,
        params={"draftId": draft, "revisionNo": revision},
    )
    if (
        media.get("id") != item["wordId"]
        or media.get("revisionNo") != revision
        or not isinstance(media.get("audio"), list)
        or not isinstance(media.get("images"), list)
        or any(
            not isinstance(row, dict)
            for slot in ("audio", "images")
            for row in media[slot]
        )
    ):
        raise PipelineError("Invalid historical media snapshot")
    return {
        "audio": sorted(media["audio"], key=lambda row: uuid_text(row.get("assetId"))),
        "images": sorted(media["images"], key=canonical),
    }


def verify_audio(client, item, draft, current, baseline):
    old = historical_media(client, item, draft, baseline["revisionNo"])
    if current["revision"] < baseline["revisionNo"] or any(
        current[slot] != old[slot] for slot in ("audio", "images")
    ):
        raise PipelineError("Task 06 media links or default audio changed")
    defaults = [row for row in current["audio"] if row["isDefault"]]
    if len(defaults) != 1 or not any(
        row["assetId"] == baseline["assetId"] for row in current["audio"]
    ):
        raise PipelineError("Task 06 audio or unique default missing")
    # Audio eligibility is checked on the exact asset immediately before and
    # after streaming. Avoid a redundant audio read; still validate every image.
    require_existing_eligible(client, {**current, "audio": []})
    evidence = []
    default_kind = None
    for link in current["audio"]:
        ident = link["assetId"]
        asset = client.asset(ident)
        digest = asset.get("sha256")
        size = asset.get("sizeBytes")
        kind = asset.get("sourceType")
        if (
            asset.get("id") != ident
            or asset.get("mediaType") != "AUDIO"
            or asset.get("format") != "MP3"
            or not approved(asset)
            or not isinstance(digest, str)
            or not SHA256.fullmatch(digest)
            or kind not in {"NATIVE", "TTS", "MANUAL", "EXTERNAL"}
            or not positive(asset.get("rowVersion"))
        ):
            raise PipelineError("Current audio asset invalid or ineligible")
        if client.preview_audio_hash(ident, size) != digest:
            raise PipelineError("Physical audio checksum mismatch")
        if client.asset(ident) != asset:
            raise PipelineError("Audio asset changed while verifying")
        if ident == baseline["assetId"] and kind != baseline["sourceType"]:
            raise PipelineError("Task 06 audio source type changed")
        if link["isDefault"]:
            default_kind = kind
        evidence.append(
            {
                "assetId": ident,
                "sha256": digest,
                "sizeBytes": size,
                "rowVersion": asset["rowVersion"],
            }
        )
    if default_kind != baseline["defaultType"]:
        raise PipelineError("Task 06 default audio type changed")
    return {"defaultType": default_kind, "audioAssets": evidence}


def stroke_result_items(plan, manifest, result):
    if (
        not isinstance(result, dict)
        or result.get("schemaVersion") != "character-stroke-result-1"
        or result.get("planFingerprint") != fingerprint(plan)
        or result.get("manifestFingerprint") != fingerprint(manifest)
        or not isinstance(result.get("items"), dict)
        or set(result["items"]) != set(plan["items"])
    ):
        raise PipelineError("Stroke association report scope mismatch")
    ids = set()
    assets = set()
    for row in result["items"].values():
        if not isinstance(row, dict) or not positive(row.get("revisionNo")):
            raise PipelineError("Invalid pinned stroke revision")
        ident = uuid_text(row.get("id"))
        asset = uuid_text(row.get("assetId"))
        if ident in ids or asset in assets:
            raise PipelineError("Duplicate character or stroke asset identity")
        ids.add(ident)
        assets.add(asset)
    return result["items"]


def failure_reason(exc):
    if isinstance(exc, UncertainRequest):
        raise exc
    if isinstance(exc, ApiError) and (
        exc.status in {401, 403, 429} or exc.status >= 500
    ):
        raise exc
    return str(exc)


def batch_character_lookup(client, characters):
    """Fresh bounded reads; never persist a cache across verification passes."""
    requested = sorted(characters)
    result = {}
    for start in range(0, len(requested), 100):
        chunk = requested[start : start + 100]
        rows = client.lookup(chunk)
        if not isinstance(rows, dict) or not set(rows).issubset(chunk):
            raise PipelineError("Unexpected character batch lookup result")
        result.update(rows)
    return result


def verify_character(
    client, hanzi, decision, manifest_item, saved, version, *, batch_latest=None
):
    ident, rev = saved["id"], saved["revisionNo"]
    latest = (
        client.lookup([hanzi]).get(hanzi)
        if batch_latest is None
        else batch_latest.get(hanzi)
    )
    exact = client.character(ident, rev)
    if (
        not matches(latest, hanzi, decision["metadata"])
        or not matches(exact, hanzi, decision["metadata"])
        or any(
            row.get("id") != ident or row["revisionNo"] != rev
            for row in (latest, exact)
        )
    ):
        raise PipelineError("Character metadata or pinned revision mismatch")
    media = client.character_media(ident, rev)
    check_media(media, ident, rev)
    if media["strokeData"] != [{"assetId": saved["assetId"], "strokeVersion": version}]:
        raise PipelineError("Pinned stroke association mismatch")
    asset = verify_asset(client, saved["assetId"], manifest_item["declaration"])
    if not approved(asset):
        raise PipelineError("Stroke asset is not eligible")
    if (
        client.asset(saved["assetId"]) != asset
        or client.character_media(ident, rev) != media
        or (batch_latest is None and client.lookup([hanzi]).get(hanzi) != latest)
    ):
        raise PipelineError("Character or stroke changed during verification")
    return {
        "id": ident,
        "revisionNo": rev,
        "assetId": saved["assetId"],
        "sha256": asset["sha256"],
        "assetRowVersion": asset["rowVersion"],
    }


def expected_links(rows, pinned):
    return [
        {
            "characterId": pinned[row["hanzi"]]["id"],
            "characterRevisionNo": pinned[row["hanzi"]]["revisionNo"],
            "position": row["position"],
            "reading": row["reading"],
        }
        for row in rows
    ]


def verify_word(client, item, draft, baseline, desired):
    word = client.word(item["wordId"], draft)
    current = snapshot(client, item, draft, word=word)
    if word.get("revisionNo") != current["revision"] or word_links(word) != desired:
        raise PipelineError(
            "Word character position, reading or pinned revision mismatch"
        )
    audio = verify_audio(client, item, draft, current, baseline)
    after = client.word(item["wordId"], draft)
    if after != word or snapshot(client, item, draft, word=after) != current:
        raise PipelineError("Word changed during verification")
    return {
        "wordId": item["wordId"],
        "revisionNo": current["revision"],
        "task06RevisionNo": baseline["revisionNo"],
        "linksVerified": len(desired),
        "hasImages": bool(current["images"]),
        **audio,
    }


def verify_coverage(
    client,
    plan,
    manifest,
    stroke_result,
    prepared,
    mappings,
    source,
    level,
    draft,
    decisions,
    audio_report,
    *,
    scope="full",
):
    if scope not in {"sample", "full"}:
        raise PipelineError("Invalid verification scope")
    started = perf_counter()
    requests_before = getattr(client, "http_request_count", None)
    initial_target = client.verify_target(level, draft)
    version = initial_target.get("rowVersion")
    if not positive(version):
        raise PipelineError("Invalid draft row version")
    validation = vocabulary_validation(prepared, plan)
    readings = contextual_decisions(validation, plan, decisions)
    all_chars = {
        char
        for row in validation["items"]
        for char in row["hanzi"]
        if HAN.fullmatch(char)
    }
    all_words = {row["sourceId"] for row in validation["items"]}
    all_positions = sum(
        bool(HAN.fullmatch(char))
        for row in validation["items"]
        for char in row["hanzi"]
    )
    full_scope = set(plan["items"]) == all_chars and set(readings) == all_words
    reconciled = reconcile(client, validation, mappings, source, level, draft)
    if reconciled.get("valid") is not True:
        raise PipelineError("Authoritative source mapping reconciliation failed")
    baseline_raw, baseline_report = read_json(ordinary_path(audio_report))
    baseline = task06_baseline(baseline_report, reconciled)
    pinned = stroke_result_items(plan, manifest, stroke_result)
    characters = {}
    words = {}
    failures = []
    initial_characters = batch_character_lookup(client, plan["items"])
    for hanzi, decision in sorted(plan["items"].items()):
        try:
            characters[hanzi] = verify_character(
                client,
                hanzi,
                decision,
                manifest["items"][hanzi],
                pinned[hanzi],
                plan["strokeVersion"],
                batch_latest=initial_characters,
            )
        except PipelineError as exc:
            failures.append(
                {"kind": "CHARACTER", "key": hanzi, "reason": failure_reason(exc)}
            )
    # A fresh batch replaces the per-item latest re-read after byte verification.
    # Compare the entire original metadata response, not only the revision number.
    post_character_batch = batch_character_lookup(client, characters)
    for hanzi in list(characters):
        if post_character_batch.get(hanzi) != initial_characters.get(hanzi):
            failures.append(
                {
                    "kind": "CHARACTER",
                    "key": hanzi,
                    "reason": "Character changed during verification",
                }
            )
            del characters[hanzi]
    for item in reconciled["items"]:
        ident = item["sourceId"]
        if ident not in readings:
            continue
        try:
            if any(row["hanzi"] not in characters for row in readings[ident]):
                raise PipelineError("Word references an unverified character")
            words[ident] = verify_word(
                client,
                item,
                draft,
                baseline[ident],
                expected_links(readings[ident], pinned),
            )
        except PipelineError as exc:
            failures.append(
                {"kind": "WORD", "key": ident, "reason": failure_reason(exc)}
            )
    # Second pass detects edits to previously verified entities and media decisions.
    # No claim of a global transaction: operator must keep content quiescent.
    final_characters = batch_character_lookup(client, characters)
    for hanzi, row in list(characters.items()):
        try:
            latest = final_characters.get(hanzi)
            asset = client.asset(row["assetId"])
            if (
                not latest
                or latest.get("id") != row["id"]
                or latest.get("revisionNo") != row["revisionNo"]
                or asset.get("rowVersion") != row["assetRowVersion"]
                or not approved(asset)
            ):
                raise PipelineError(
                    "Character or stroke changed after initial verification"
                )
        except PipelineError as exc:
            failures.append(
                {"kind": "CHARACTER", "key": hanzi, "reason": failure_reason(exc)}
            )
            del characters[hanzi]
    for item in reconciled["items"]:
        ident = item["sourceId"]
        if ident not in words:
            continue
        row = words[ident]
        try:
            current = snapshot(client, item, draft)
            if current["revision"] != row["revisionNo"] or any(
                link["hanzi"] not in characters for link in readings[ident]
            ):
                raise PipelineError(
                    "Word or pinned character changed after initial verification"
                )
            for evidence in row["audioAssets"]:
                asset = client.asset(evidence["assetId"])
                if (
                    asset.get("id") != evidence["assetId"]
                    or asset.get("mediaType") != "AUDIO"
                    or asset.get("format") != "MP3"
                    or asset.get("rowVersion") != evidence["rowVersion"]
                    or asset.get("sha256") != evidence["sha256"]
                    or asset.get("sizeBytes") != evidence["sizeBytes"]
                    or not approved(asset)
                ):
                    raise PipelineError(
                        "Audio decision changed after initial verification"
                    )
            require_existing_eligible(client, {**current, "audio": []})
        except PipelineError as exc:
            failures.append(
                {"kind": "WORD", "key": ident, "reason": failure_reason(exc)}
            )
            del words[ident]
    coverage = client.coverage(level, draft)
    final_target = client.verify_target(level, draft)
    if final_target.get("rowVersion") != version:
        failures.append(
            {
                "kind": "SCOPE",
                "key": "draft",
                "reason": "Draft changed during verification",
            }
        )
    if (
        coverage.get("levelId") != level
        or coverage.get("draftId") != draft
        or any(
            type(coverage.get(key)) is not int or coverage[key] < 0
            for key in COVERAGE_FIELDS
        )
    ):
        raise PipelineError("Invalid live backend coverage response")
    defaults = Counter(row["defaultType"] for row in words.values())
    positions = sum(row["linksVerified"] for row in words.values())
    selected_positions = sum(len(rows) for rows in readings.values())
    linked_chars = {row["hanzi"] for ident in words for row in readings[ident]}
    expected = {
        "totalWords": len(all_words),
        "wordsWithAudio": len(words),
        "wordsWithDefaultAudio": len(words),
        "wordsWithNativeDefault": defaults["NATIVE"],
        "wordsWithTtsDefault": defaults["TTS"],
        "wordsWithImages": sum(row["hasImages"] for row in words.values()),
        "totalLinkedCharacters": len(linked_chars),
        "charactersWithStroke": len(linked_chars),
    }
    backend_agrees = coverage["totalWords"] == len(all_words) and all(
        coverage[key] == value if full_scope else coverage[key] >= value
        for key, value in expected.items()
        if key != "totalWords"
    )
    if not backend_agrees:
        failures.append(
            {
                "kind": "COVERAGE",
                "key": "draft",
                "reason": "Aggregate coverage differs from verified items",
            }
        )
    if scope == "full" and not full_scope:
        failures.append(
            {
                "kind": "SCOPE",
                "key": "draft",
                "reason": "Full scope requires every Han character and word",
            }
        )
    scope_passed = (
        not failures
        and len(characters) == len(plan["items"])
        and len(words) == len(readings)
        and positions == selected_positions
    )
    requests_after = getattr(client, "http_request_count", None)
    return {
        "schemaVersion": "character-coverage-1",
        "performance": {
            "elapsedSeconds": round(perf_counter() - started, 3),
            "httpRequests": (
                requests_after - requests_before
                if isinstance(requests_after, int) and isinstance(requests_before, int)
                else None
            ),
        },
        "completed": True,
        "scope": scope,
        "planFingerprint": fingerprint(plan),
        "manifestFingerprint": fingerprint(manifest),
        "mappingChecksum": reconciled["mappingChecksum"],
        "task06ReportChecksum": checksum(baseline_raw),
        "levelId": level,
        "draftId": draft,
        "expected": {
            "characters": len(all_chars),
            "words": len(all_words),
            "links": all_positions,
        },
        "selected": {
            "characters": len(plan["items"]),
            "words": len(readings),
            "links": selected_positions,
        },
        "verified": {
            "charactersWithMetadataAndStroke": len(characters),
            "wordsWithLinksAndPreservedAudio": len(words),
            "links": positions,
        },
        "draftRowVersionBefore": version,
        "draftRowVersionAfter": final_target.get("rowVersion"),
        "backendCoverage": coverage,
        "backendCoverageAgrees": backend_agrees,
        "scopePassed": scope_passed,
        "fullAcceptance": scope == "full"
        and full_scope
        and scope_passed
        and positions == all_positions,
        "characters": characters,
        "words": words,
        "failures": failures,
        "snapshotWarning": "Per-item live reads, not a global transaction. Run with no concurrent content or media changes. Original Task 06 report is trusted local evidence; historical links and current bytes are independently read.",
    }
