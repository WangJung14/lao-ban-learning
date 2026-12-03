# Hybrid audio upload (simplified Task 06)
 
V19 supersedes the previous mandatory storage authorization and rights review workflow. There is one workflow, not separate personal and production modes. The source manifest retains attribution, provider, digest and upstream license claims; missing license metadata is recorded as unknown. This is not a legal clearance. New assets remain pending quality review, and explicit restrictions still block links.

## Upload and resume

Run from data-pipeline with the backend running in local profile, IDENTITY_ENABLED=true and MEDIA_STORAGE_ENABLED=true. Use the original vocabulary mapping export and the original checkpoint (including the previous 5-item checkpoint, if present). Keep private data and reports out of Git.

```powershell
New-Item -ItemType Directory -Force .pipeline/hybrid-state,.pipeline/hybrid-reports | Out-Null
$hybridArgs = @(
    "--prepared", "data/processed/hsk1.json",
    "--manifest", "data/media/native-hsk1-hybrid/manifest.json",
    "--id-mode", "raw",
    "--mappings", ".pipeline/reports/<vocabulary-run-uuid>/source-mappings.json",
    "--source", "hanzii-hsk1",
    "--level-id", "<level-uuid>",
    "--draft-id", "<draft-uuid>",
    "--checkpoint", ".pipeline/hybrid-state/hsk1-sample.sqlite"
)
python -m laoban_pipeline media hybrid upload @hybridArgs --output ".pipeline/hybrid-reports/upload-$(Get-Date -Format 'yyyyMMdd-HHmmss')"
```

The upload command automatically selects all validated manifest rows. A matching existing checkpoint is extended atomically; old declaration metadata, idempotency keys, verified asset IDs, and association records are preserved. A conflicting dataset, actor, mapping, or recording identity is rejected. No new authorization JSON is required. The old --authorization option remains only for legacy subset replay. Do not supply it when expanding to the full manifest.

Use resume with the same args and a fresh report path after interruption. Resume does not extend the saved scope. Only use --retry-terminal after inspecting a confirmed FAILED or EXPIRED upload; never discard the checkpoint after an uncertain write.

```powershell
python -m laoban_pipeline media hybrid status --checkpoint .pipeline/hybrid-state/hsk1-sample.sqlite
```

Next export the quality review queue, record explicit batch quality decisions after listening, associate and verify. Rights decisions are optional; the existing API remains available to record an actual restriction. Never auto-mark a license CLEARED. See HYBRID_AUDIO_ACCEPTANCE_GUIDE.md. Reports use a fresh sibling directory outside all input folders.
