"""Authorized, resumable ingestion. Server is the authority on upload state."""

import json
import unicodedata
from pathlib import Path

from laoban_pipeline.client import ApiError, UncertainRequest, uuid_text
from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.reader import read_json

from .checkpoint import canonical, fingerprint
from .manifest import ordinary_path, read_clip, validate_evidence

DECLARATION_FIELDS = (
    "format",
    "sizeBytes",
    "sha256",
    "sourceType",
    "provider",
    "sourceReference",
    "licenseReference",
    "provenance",
)
RUN_FIELDS = (
    "backend",
    "actorId",
    "levelId",
    "draftId",
    "sourceName",
    "vocabularyRunId",
    "mappingChecksum",
    "manifestChecksum",
    "preparedChecksum",
    "sourceChecksum",
    "idMode",
)


def required_text(value, limit, field_name):
    if (
        not isinstance(value, str)
        or not value
        or value != value.strip()
        or len(value.encode("utf-16-le", errors="surrogatepass")) // 2 > limit
        or any(unicodedata.category(c) in {"Cc", "Cs"} for c in value)
    ):
        raise PipelineError(
            f"Invalid {field_name}: required text, max {limit} UTF-16 units, "
            "no outer whitespace or control characters"
        )
    return value


def declared_license(item):
    """Record upstream metadata without claiming that rights were reviewed."""
    selected = item["selected"]
    metadata = item["sourceMetadata"].get("provider")
    for value in (
        selected.get("license"),
        metadata.get("license") if isinstance(metadata, dict) else None,
    ):
        if isinstance(value, str) and value.strip():
            return required_text(value.strip(), 2000, "source license")
    return "Not recorded in source metadata"


def declarations(plan: dict, authorization: Path | None = None) -> dict:
    """Build deterministic declarations; legacy files remain supported for replay."""
    if authorization is None:
        document = {
            "schemaVersion": "hybrid-storage-authorization-1",
            "manifestChecksum": plan["manifestChecksum"],
            "items": [
                {
                    "sourceId": item["sourceId"],
                    "sha256": item["sha256"],
                    "allowStorage": True,
                    "licenseReference": declared_license(item),
                    "evidence": "Source metadata recorded; rights not reviewed",
                }
                for item in plan["items"]
            ],
        }
    else:
        _, document = read_json(ordinary_path(authorization))
    if (
        plan.get("valid") is not True
        or not isinstance(document, dict)
        or document.get("schemaVersion") != "hybrid-storage-authorization-1"
        or document.get("manifestChecksum") != plan["manifestChecksum"]
        or not isinstance(document.get("items"), list)
    ):
        raise PipelineError("Authorization must bind the validated manifest")
    items = {item["sourceId"]: item for item in plan["items"]}
    result = {}
    seen = set()
    for permission in document["items"]:
        if not isinstance(permission, dict):
            raise PipelineError("Invalid authorization row")
        ident = permission.get("sourceId")
        if not isinstance(ident, str) or ident not in items or ident in seen:
            raise PipelineError("Unknown or duplicate authorization source ID")
        seen.add(ident)
        item = items[ident]
        if permission.get("sha256") != item["sha256"]:
            raise PipelineError("Authorization checksum mismatch")
        if permission.get("allowStorage") is False:
            continue
        if permission.get("allowStorage") is not True:
            raise PipelineError("Explicit boolean permission to store is required")
        license_ref = required_text(
            permission.get("licenseReference"), 2000, "licenseReference"
        )
        reason = required_text(permission.get("evidence"), 2000, "storage evidence")
        provider = required_text(item["selected"].get("provider"), 100, "provider")
        provenance = {
            "sourceName": plan["sourceName"],
            "sourceId": ident,
            "hanzi": item["hanzi"],
            "pinyin": item["pinyin"],
            "selected": item["selected"],
            "sourceMetadata": item["sourceMetadata"],
            "manifestEvidence": item.get("manifestEvidence", {}),
            "storageEvidence": reason,
        }
        validate_evidence(provenance)
        # Conservative bound; PostgreSQL remains the exact JSONB authority.
        if len(canonical(provenance).encode("utf-8")) > 16000:
            raise PipelineError("Provenance too large for media declaration")
        result[ident] = {
            "format": "MP3",
            "sizeBytes": item["sizeBytes"],
            "sha256": item["sha256"],
            "sourceType": item["sourceType"],
            "provider": provider,
            "sourceReference": "hybrid:"
            + fingerprint(
                {
                    "source": plan["sourceName"],
                    "id": ident,
                    "sha256": item["sha256"],
                    "provider": provider,
                    "selected": item["selected"],
                    "metadata": item["sourceMetadata"],
                }
            ),
            "licenseReference": license_ref,
            "provenance": provenance,
        }
    if not result:
        raise PipelineError("No explicitly authorized audio items")
    return result


def declaration_identity(declaration):
    # Operator license notes are immutable but are not recording identity.
    provenance = dict(declaration["provenance"])
    provenance.pop("storageEvidence", None)
    return {
        key: value
        for key, value in {**declaration, "provenance": provenance}.items()
        if key != "licenseReference"
    }


def bind_manifest_scope(store, plan, *, expand=False):
    """Preserve legacy declarations and resume keys; only upload expands scope."""
    current = declarations(plan)
    saved = {row["source_id"]: json.loads(row["declaration"]) for row in store.rows()}
    for ident, declaration in saved.items():
        if ident not in current or not jsonb_equal(
            declaration_identity(declaration), declaration_identity(current[ident])
        ):
            raise PipelineError("Saved declaration conflicts with manifest identity")
    if saved and not expand:
        effective = saved
    else:
        effective = {**current, **saved}
    store.bind(run_identity(plan), effective, extend=expand)
    return effective


def jsonb_equal(left, right):
    # PostgreSQL JSONB treats booleans as distinct from numbers.
    if type(left) is bool or type(right) is bool:
        return type(left) is type(right) and left == right
    if isinstance(left, dict) and isinstance(right, dict):
        return left.keys() == right.keys() and all(
            jsonb_equal(left[key], right[key]) for key in left
        )
    if isinstance(left, list) and isinstance(right, list):
        return len(left) == len(right) and all(
            jsonb_equal(a, b) for a, b in zip(left, right)
        )
    return left == right


def same_declaration(asset: dict, declaration: dict) -> bool:
    return (
        type(asset.get("sizeBytes")) is int
        and all(
            jsonb_equal(asset.get(field), declaration[field])
            for field in DECLARATION_FIELDS
        )
        and asset.get("mediaType")
        == {"MP3": "AUDIO", "HANZI_WRITER_JSON": "STROKE_DATA"}.get(
            declaration["format"]
        )
    )


def verify_asset(client, asset_id: str, declaration: dict) -> dict:
    asset = client.asset(asset_id)
    if (
        asset.get("id") != asset_id
        or not same_declaration(asset, declaration)
        or asset.get("status") != "READY"
    ):
        raise PipelineError("Asset declaration or storage status conflicts")
    uuid_text(asset.get("objectId"))
    if client.preview_hash(asset_id, declaration["sizeBytes"]) != declaration["sha256"]:
        raise PipelineError("Physical backend media checksum mismatch")
    return asset


def observe(store, ident, upload, declaration):
    if (
        not isinstance(upload, dict)
        or upload.get("format") != declaration["format"]
        or upload.get("sha256") != declaration["sha256"]
        or type(upload.get("sizeBytes")) is not int
        or upload["sizeBytes"] != declaration["sizeBytes"]
    ):
        raise PipelineError("Upload response does not match declaration")
    upload_id = uuid_text(upload.get("id"))
    status = upload.get("status")
    if status == "COMPLETED":
        uuid_text(upload.get("assetId"))
    elif upload.get("assetId") is not None:
        raise PipelineError("Noncompleted upload returned an asset")
    store.observe(ident, upload_id, status)
    return upload_id, status


def upload_item(client, store, ident, declaration, raw, *, retry_terminal=False):
    row = store.item(ident)
    if row["asset_id"]:
        verify_asset(client, row["asset_id"], declaration)
        store.verified_asset(ident, row["asset_id"])
        return
    if not row["key"]:
        # Never infer equivalence from file digest alone.
        matches = [
            asset
            for asset in client.assets_by_digest(declaration["sha256"])
            if same_declaration(asset, declaration)
        ]
        if len(matches) > 1:
            raise PipelineError("Multiple exact assets; manual reconciliation required")
        if matches:
            asset_id = uuid_text(matches[0].get("id"))
            verify_asset(client, asset_id, declaration)
            store.verified_asset(ident, asset_id)
            return
    key = store.begin_attempt(ident)
    row = store.item(ident)
    # Replay initialization only with the original durable key.
    upload = (
        client.upload(row["upload_id"])
        if row["upload_id"]
        else client.initialize(declaration, key)
    )
    upload_id, status = observe(store, ident, upload, declaration)
    if status in {"FAILED", "EXPIRED"}:
        if not retry_terminal:
            raise PipelineError("Terminal upload; explicit retry-terminal required")
        key = store.begin_attempt(ident, terminal=status)
        upload = client.initialize(declaration, key)
        upload_id, status = observe(store, ident, upload, declaration)
    if status in {"INITIATED", "UPLOADED"}:
        # Restage also on UPLOADED, to recover a missing staging file.
        upload = client.stage(upload_id, raw)
        upload_id, status = observe(store, ident, upload, declaration)
        if status == "UPLOADED":
            upload = client.complete(upload_id)
            upload_id, status = observe(store, ident, upload, declaration)
    if status != "COMPLETED":
        raise PipelineError("Upload did not reach COMPLETED")
    asset_id = uuid_text(upload.get("assetId"))
    verify_asset(client, asset_id, declaration)
    store.verified_asset(ident, asset_id)


def batch_upload(client, store, plan, authorized, root, *, retry_terminal=False):
    identity = run_identity(plan)
    run_id = store.bind(identity, authorized)
    print(f"Hybrid run: {run_id}", flush=True)
    items = {item["sourceId"]: item for item in plan["items"]}
    total = len(authorized)
    for number, ident in enumerate(sorted(authorized), 1):
        item = items[ident]
        declaration = authorized[ident]
        try:
            client.verify_target(plan["levelId"], plan["draftId"])
            word = client.word(item["wordId"], plan["draftId"])
            if (
                word.get("id") != item["wordId"]
                or word.get("draftId") != plan["draftId"]
                or word.get("hanzi") != item["hanzi"]
                or word.get("pinyin") != item["pinyin"]
            ):
                raise PipelineError("Current vocabulary changed before upload")
            raw = read_clip(root, item["file"], item["sha256"])
            if len(raw) != declaration["sizeBytes"]:
                raise PipelineError("Local audio size changed")
            upload_item(
                client, store, ident, declaration, raw, retry_terminal=retry_terminal
            )
        except (PipelineError, OSError) as exc:
            store.failure(
                ident,
                str(exc)
                if isinstance(exc, PipelineError)
                else "Local file unavailable",
            )
            print(
                f"Upload {number}/{total}: STOPPED at sourceId={ident!r}; "
                f"{store.item(ident)['error']}; resume with same checkpoint",
                flush=True,
            )
            if isinstance(exc, (UncertainRequest, ApiError)):
                raise
            raise PipelineError("Upload blocked; inspect checkpoint status") from None
        print(f"Upload {number}/{total}: asset verified", flush=True)
    return store.summary()


def run_identity(plan):
    identity = {key: plan[key] for key in RUN_FIELDS}
    # Bind immutable mapping identities, excluding observed current revisions.
    identity["mappingItems"] = [
        [
            item["sourceId"],
            item["wordId"],
            item["importJobId"],
            item["originalRevisionNo"],
        ]
        for item in plan["items"]
    ]
    return identity
