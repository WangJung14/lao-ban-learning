# MVP submission path — proposed priority, 14 Dec 2026
Baseline ad020ec7: Maven verify 261 tests, 260 passed, 1 skipped; V39 and V40 PostgreSQL tests passed. Java format failed on two test lines, corrected in this increment. No gate signoff or merge authorization.

## Count and scope
The original 86-task inventory remains unchanged. A0 8 and A1 5 have design/implementation candidates, not accepted gates. Proposed submission scope is 48 tasks (13 existing candidates + 35 open/acceptance tasks): A2 5, A3 10, A4 1, A5 15, A8 4 (09T.03, T.05, T.06, T.08). Defer A6 7, A7 28, plus R.15/T.07/T.09 (3) from this local academic delivery proposal, not from commercial/public release requirements. Original approvals and gates remain HOLD. M1+ and M2 not silently removed from approved future scope. A real public release still needs all applicable release gates.

## Critical path
1. P0: 09S.03–05 — close C03/C04, current reviewed materialization, legacy identity reconciliation, validation approval, publication/rollback/outbox; real corpus and rights checks with human reviewers. Existing snapshot is not a release.
2. P1: 09R.02–04, 09R.06 — companion package, independent verifier, authorized discovery/download and signed offline lease. Reuse existing Catalog V1; do not replace storage/search.
3. P2: 09T.01, 09S.06 — independent backend acceptance/freeze. Then explicitly open Admin/Mobile phase. 09S.09 minimal admin workflows.
4. P3: 09R.08–11, 09M.03–05, 09D.02, 09C.01 — native/SQLite install, owner/session isolation, offline lease, FSRS, atomic local review and due queue.
5. P4: 09D.03, 09K.04, 09L.02, 09H.03, 09I.01–03, 09N.01, 09P.01, 09Q.01 — actual flashcard/quiz/audio/stroke/history/progress/accessibility.
6. P5: 09R.12–13, 09T.03/05/06/08 — encrypted local backup/restore, independent acceptance on actual device and corpus, final local submission verdict. No public deployment before separate release gates.

## Operator preflight (C03/C04)
Run against an isolated local/test database already migrated to V40, not production, using an existing read-only PostgreSQL account and actual D1 authoring draft UUID (not the old Catalog draft ID). Do not include credentials in evidence or use a made-up UUID. From repo root:
```powershell
$env:PGOPTIONS = "-c default_transaction_read_only=on -c statement_timeout=30000"
psql -X -A -t -v ON_ERROR_STOP=1 -v "draft_id=$d1DraftId" -f backend/src/main/resources/learning/d1-mvp-preflight.sql
```
Use existing PGHOST, PGPORT, PGDATABASE, PGUSER and secure authentication. Save the single JSON row to a private evidence file if desired. If draftFound=false stop, do not treat empty counts as success. Check catalogWords=504 for full HSK1; wordsMissingLexicalReading, wordsMissingEligibleAudio, wordsMissingCurrentAttestation and legacyConflictCount identify remaining work. The audioQueue contains exact candidate pins and current decision CAS reference; listen to original local storageKey file and independently verify SHA-256 and size. No approval inferred from this report; currentAttestations counts server evidence, not independent new listening. Missing/blocked audio stays blocked. Keep report private (IDs, content, asset pins). Legacy collisions are a review queue, not mapping approval. Do not insert SQL decisions or bypass service authorization. V39 internal service still requires an authorized operator integration path; no public API introduced. Physical bytes, linguistic signoff, publication eligibility explicitly false.

## Stop doing for submission
No new benchmark tiers, 50K optimization, optional matching/cloze, cloud sync, custom decks, advanced writing/grammar or production deployment. No arbitrary shortening of security gates or fabricated evidence. User must confirm if academic demo scope is different from approved M1.
