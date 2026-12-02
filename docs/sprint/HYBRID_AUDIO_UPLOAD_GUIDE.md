# Task 06 — authorized batch upload and resume

Do not use real data until the source reconciliation plan passes and permission
to store the selected recordings is established. The operator supplies a
private JSON authorization file, not a blanket permission switch. Review and
usage rights stay pending. No publication or association at upload stage.

First follow HYBRID_AUDIO_PREFLIGHT_GUIDE.md to import vocabulary if necessary,
export the mapping from the original completed import, and run hybrid plan.
Create separate private directories under .pipeline for authorizations and
checkpoints (not under the mapping report or original input directory).
Use a fresh --output directory on every invocation.

Authorization file schema example (replace values with actual evidence):

```json
{
  "schemaVersion": "hybrid-storage-authorization-1",
  "manifestChecksum": "<from validation.json>",
  "items": [
    {
      "sourceId": "<exact source ID from plan>",
      "sha256": "<exact audio digest>",
      "allowStorage": true,
      "licenseReference": "<verified permission/license reference>",
      "evidence": "<basis for permission to store this recording>"
    }
  ]
}
```

The plan command generates storage-authorization-template.json with every
allowStorage set to false and empty evidence. Copy it to the private
authorizations directory; set true only for recordings you have verified.
Rows explicitly false are skipped. Start with a small subset;
the entire authorization set is frozen for that checkpoint. Do not expand or
modify it on resume; a separate run with disjoint authorized items requires
a separate checkpoint. After a sample run is fully resolved and verified,
a final full-scope run may reuse exact existing assets if declarations are
identical; keep all prior checkpoints. Never start a fresh overlapping run
while an older run has an uncertain write or unresolved conflict. Do not
run two imports at once against the same target.
Exact matching assets are reused; deduplication across independent concurrent
checkpoints is not guaranteed. Missing checkpoint after an uncertain initialize
requires manual investigation; do not simply create a new run.

PowerShell (from data-pipeline; replace placeholders, not literal values):

```powershell
New-Item -ItemType Directory -Force .pipeline/authorizations,.pipeline/hybrid-state,.pipeline/reports | Out-Null
python -m laoban_pipeline media hybrid upload --prepared data/processed/hsk1.json --manifest data/media/native-hsk1-hybrid/manifest.json --id-mode raw --mappings ".pipeline/reports/<vocabulary-run-uuid>/source-mappings.json" --source hanzii-hsk1 --level-id "<level-uuid>" --draft-id "<draft-uuid>" --authorization .pipeline/authorizations/storage.json --checkpoint .pipeline/hybrid-state/hsk1-sample.sqlite --output .pipeline/reports/hybrid-upload-01
python -m laoban_pipeline media hybrid status --checkpoint .pipeline/hybrid-state/hsk1-sample.sqlite
```

If interrupted, use the identical upload parameters with action resume and
a fresh output directory. Keep the original checkpoint and authorization
file. Each invocation revalidates source files and authoritative mappings;
an uncertain write stops the batch and the next invocation reads server
state before proceeding. Only use --retry-terminal after confirming
FAILED or EXPIRED from backend and fixing the cause. This creates a new
attempt, never a new key for an uncertain in-flight request.

Sequential upload displays one progress line per item; offline validation
reports every 25. Preview verifies physical bytes before recording
ASSET_CREATED. The report is a local snapshot; pending review/rights and
association will be handled independently. Store checkpoints and reports
privately; do not commit or delete them. Run full unittest/Ruff before
starting real uploads.
