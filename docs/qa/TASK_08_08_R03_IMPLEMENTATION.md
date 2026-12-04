# Task 08.08-R03 — Admin release history query optimization (QA08-008)

## Scope and implementation

- Endpoint: GET /api/v1/admin/levels/{id}/releases, and shared single-release admin lookup.
- Previously: two history statements (count and page) plus one rights statement per release with a digest; an open managed draft also loaded the complete candidate validation data solely to hash canonical content.
- Now: one history statement with a materialized, ID-ordered selected page, a total count CTE and a left join retaining total metadata on empty pages. The selected page bounds work for the existing live counters.
- Latest text rights are joined with LEFT JOIN LATERAL by exact release ID and sealed content digest, ordered by decision_sequence DESC; status, decision ID and offline_allowed are mapped together. Missing decision remains PENDING / null / false. Decisions for another digest never override a seal.
- At most one open managed draft per level (existing V21 unique partial index). Only that row needs enrichment. A dedicated draftContentDigest method uses the exact canonical content SQL already used by validation, without loading words, links, characters, assets and topic validation results, then reads the latest decision for the calculated digest.
- Admin get and label response also reuse this path. Publication, rollback, complete validation, authorization, live media counts, pagination order and API response schema are unchanged. No migration or source-data mutation.

## Query budget

Count the release-history repository SQL entry points, excluding fixed authentication/session/active-admin authorization statements. This is not a claim about PostgreSQL internal subplan loops, rows read or elapsed time.

| Page | Previously (static) | Now (static) |
|---|---:|---:|
| Empty page | 2 | 1 |
| N sealed releases | 2 + N | 1 |
| N sealed releases + one open draft | 2 + N + 8 | 3 |

The prior draft overhead comprises draft lookup, six candidate statements and one rights statement. The new budget comprises one page+count, one canonical digest projection and one rights statement only when the open draft is present. The existing authorization remains mandatory. Existing per-release live count subqueries remain inside the single page SQL; SQL work is not constant-time as page size/membership grows. Query-plan and latency measurements remain R07 work.

## Regression

ContentManagementTest.adminReleaseHistoryUsesConstantQueryBudgetAndCurrentDigestRights creates 99 synthetic retired releases (98 sealed, one legacy) and one managed draft, then performs authenticated HTTP requests with page sizes 1 and 100. It checks order, total count, empty page metadata, most recent exact-digest decision, decision ID, offline flag, stale draft digest, unauthorized/forbidden responses, and uses a real JdbcTemplate spy to verify 1 page call and 0 or 2 draft-only calls, with no full candidate reads. Fixtures are test-only and do not grant actual content rights. Existing managed publication/rollback/validation tests remain required.

Status: implementation and tests added; confirm CI on final commit and independent QA re-audit before closing QA08-008. No merge or actual performance benchmark claimed.
