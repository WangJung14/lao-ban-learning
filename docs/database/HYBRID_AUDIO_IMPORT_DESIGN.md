# Task 06 — Hybrid Audio Import Design

Baseline: merged Task 05 (develop 3aa976b). Implementation is split into ten small commits/subtasks, with independent QA before real ingestion. V19 supersedes mandatory rights review. No public catalog, UI, R2, model downloads or audio rewriting.

## Inputs and scope

Prepared-1 vocabulary dataset, native-audio-merged-1 manifest and its digest-named clips, authoritative source-mapping-1 export from a completed vocabulary import, target managed level/draft. HSK1 expects 504 items (461 native, 43 TTS; operator must measure locally). Never assume these counts for other datasets. A manifest is evidence, not permission or quality approval.

Audio IDs have two documented namespaces: raw ID (native.py read_native_requests) and SHA-256 of the UTF-8 source ID (requests.py read_requests). Require explicit raw or hashed mode for the entire manifest. Preserve leading zeros; exact source namespace and source ID, not Hanzi-only matching. Normalize text with existing normalize_text for comparison to prepared data; do not discard tone marks or change audio. Backend current Pinyin must equal prepared Pinyin exactly. No guessing, cross-source merge or mapping reassignment.

## Milestones and contracts

| Task | Deliverable / acceptance |
|---|---|
| 06.01 | This design and boundaries |
| 06.02 | Offline strict manifest validation; full bijection; digest-named bounded MP3, FFprobe+FFmpeg decode, provenance classification; no writes to source |
| 06.03 | Read-only authenticated plan: verify source export checksums, exact authoritative mapping, active draft and current word; fail closed on mismatch |
| 06.04 | Typed media client; 200/201 init replay; bounded preview, no blind retry on uncertain writes |
| 06.05 | Durable local SQLite run/item/attempt/decision state with exclusive process lock |
| 06.06 | Initialize/stage/complete through API; verify declaration, object and asset; sequential groups of 25 |
| 06.07 | Export review queue; explicit per-asset decisions, expected rowVersion, evidence and audit |
| 06.08 | Read current word/media, merge eligible links, PUT expected revision; verify and reconcile lost responses |
| 06.09 | Full per-item preview hash + metadata and coverage reconciliation |
| 06.10 | Synthetic mock + real backend smoke, interruption tests, full CI and independent retest; operator runs approved real sample then full dataset |

CLI under media hybrid: validate, plan, upload, review-export, review-apply, associate, resume, status, verify. Only validate and plan in Milestone 1. Validate is offline. Plan reads only business data (login/refresh may update auth state). Reports are private, new output directory only, no overwrite. A plan is a snapshot, not authority to write; revalidate before each write in later milestones.

## State and recovery

Run identity: backend origin, actor UUID, level/draft UUID, source namespace, prepared/source/manifest/mapping hashes, explicit ID mode. Item: source ID, word UUID, expected reading, clip SHA, stable declaration and provenance, upload attempt/key/UUID, asset UUID, observed review/rights/version, last observed revision, failure code. Persist attempt before any network write; never persist credentials or tokens. Unique run identity prevents accidental reruns within same checkpoint. Bind backend to authoritative import job/mapping identity; a recreated database at same URL cannot be treated as original. Recheck target/identity on resume.

VALIDATED -> MAPPED -> INITIATED -> STAGED -> ASSET_CREATED -> APPROVED -> ASSOCIATED -> VERIFIED. Persist observed state, not intended success. Retryable failures and conflicts are separate from completed state. Upload replay uses same actor/key and declaration; 200 replay or 201 creation. Before new attempt on expired/failed upload read terminal status; never generate new key on uncertain outcome. Lost response on complete: GET upload, verify asset. Asset reuse requires exact full declaration identity, not just SHA; multiple matching assets are conflict. Lost checkpoint or different actor requires explicit reconciliation, no promise of global exactly-once. Do not delete final files. Recheck bytes against digest before stage. No concurrent writers to same checkpoint.

Association replaces whole slot. Read current word + media revision together; if snapshots differ fail closed and require reconciliation. Recheck current Hanzi/Pinyin, all existing assets and incoming eligibility. Preserve eligible existing links and manual defaults; if default ownership uncertain keep it. Native over TTS only when provably pipeline-owned selection; otherwise preserve. Report ineligible links rather than silently claiming retained. Never write no-op. PUT expectedRevisionNo, GET to verify; on timeout/409 reconcile, do not blindly repeat. If content changes, stop item; do not overwrite concurrent admin intent. Image and historical revisions protected by backend.

## Rights and quality

Technical decode != pronunciation. Native may omit audioSourceType: classify only recognized native providers, reject inconsistent explicit type. TTS must explicitly identify KOKORO_TTS. Retain selected and sourceMetadata evidence; unknown or unverified license remains unresolved, never invent license. V19 and the simplified pipeline supersede mandatory rights review: automatically copy the upstream license claim or record that it is absent, never fabricate a verified license. No authorization file is required. Quality approval remains necessary; explicit RESTRICTED blocks linking and coverage, while PENDING is informational, not legal clearance. Existing local clips unchanged. Full coverage depends on quality, integrity and mapping checks. Upload can extend a matching existing checkpoint while preserving its immutable legacy declarations and durable attempts.

## Security / performance

Loopback-only BackendClient, no redirects/proxies, no remote URL fetching from metadata, no credentials in reports. Local paths: reject redirected components (symlink/junction/reparse point), exact digest clip path, bounded 2 MiB bytes, use private directories; not race-proof against hostile local writer. FFmpeg/ffprobe decode only; no transcoding or normalization. Manifest prepared data read limit inherited from reader; initial full dataset max 10,000 audio items, not a Dictionary-wide limit. Later partitioned runs for larger sets. See the Task 06 QA follow-up record for measured benchmarks and future optimization scope. CI uses only generated synthetic fixtures.

## Acceptance

Full backend and pipeline CI on exact HEAD, Windows security retest, no unresolved blockers. Synthetic first; then 5, 25, 504 real items and rerun with explicit operator quality review. All source mappings, checksums, current revisions, existing audio preservation, no-op replay, and per-item physical preview verified. Quality-pending or explicitly restricted assets prevent full coverage but are not bypassed. No automatic publish. Task 07 character/strokes and Task 08 public catalog remain out of scope.
