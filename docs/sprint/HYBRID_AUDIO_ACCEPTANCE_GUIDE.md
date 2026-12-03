# Task 06 — review, association and verification

Complete the preflight and source mapping first. The upload guide describes
the shared arguments. Every command below uses the same prepared, manifest,
id-mode, mappings, source, level, draft and checkpoint; provide
a fresh --output directory for each invocation. Keep private inputs outside
the output folder. Commands never modify the source audio.

- media hybrid upload: all validated manifest items (extends a matching checkpoint).
  Resume uses only the saved scope; legacy --authorization is optional. All assets
  must be physically verified; no automatic quality approval or legal clearance.
- media hybrid review-export: review-queue.csv and review-queue.json contain
  source ID, digest, asset ID, file, provenance reference and observed version.
  Listen locally or explicitly accept a sampled batch with honest evidence.
- media hybrid review-apply: add --decisions pointing to a private JSON file.
  Each decision is explicit. No inferred approvals. Rights review is optional (V19). Review and rights may be
  decided separately; versions must match. To apply both in one document,
  put review first at current version and rights second at current version+1.
  A concurrent change stops the run; export fresh queue and inspect.
  review-results.json records verified decisions, unverified active item and
  not-attempted count even when interrupted during execution.
- media hybrid associate: merges into current audio slot; preserves every
  existing default because selection ownership cannot reliably be inferred
  from asset provenance. Existing ineligible links block replacement rather
  than silently disappearing. A pending/restricted incoming asset is skipped,
  reported and causes nonzero exit. A lost PUT response is reconciled against
  durable intent; a changed revision conflicts instead of automatic rebasing.
  association-results.json records partial verified/blocked/unverified items
  and not-attempted count. Reports are per invocation, not a global snapshot.
  A hard kill or unwritable report path may prevent report emission; keep SQLite.
- media hybrid verify: checks source bytes, current word and links, asset
  declaration, physical Preview digest, default audio bytes and backend counts.
  coverage.json and failures.csv distinguish subset acceptance from full scope.
  Exit 0 means the saved checkpoint scope passed. fullAcceptance must
  also be true to accept the complete mapped dataset. No global snapshot:
  run without concurrent content edits. Neither result establishes legal
  rights or pronunciation quality beyond the ADMIN's recorded decisions.

Decision JSON format (example only; use actual evidence/IDs):

```json
{
  "schemaVersion": "hybrid-review-decisions-1",
  "runId": "<run id from review-queue.json>",
  "items": [
    {
      "sourceId": "<exact source id>",
      "assetId": "<asset uuid>",
      "sha256": "<exact clip digest>",
      "slot": "review",
      "decision": "APPROVED",
      "expectedRowVersion": 1,
      "reason": "<actual quality assessment>",
      "evidence": "<actual evidence reference>"
    }
  ]
}
```

Allowed review decisions APPROVED/REJECTED; rights CLEARED/RESTRICTED.
Combined reason/evidence must fit the backend 500-character limit. Do not
copy example values as real approval. If a write response is lost, repeat
the identical command with the same checkpoint and decision file; a fresh
output directory is required. Keep a backup of the checkpoint; do not
delete to resolve conflict.

## Synthetic acceptance

CI disposable backend smoke extends the vocabulary import fixture using
FFmpeg-generated sine tones, simulated lost completion response, explicit
fixture-only decisions, a manually selected default, replay without new
revision, and physical coverage verification. No real audio in CI.
Run Python tests/Ruff and full backend Maven verify. The developer must
verify CI on exact final HEAD, then QA independently tests Windows and
actual permitted sample data. 504-item real ingestion is not part of the
automated smoke and must be executed by the operator. Rights PENDING does not prevent an otherwise eligible link; RESTRICTED still does.
