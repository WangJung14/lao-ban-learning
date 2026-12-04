# Task 08.08-R06 — Security & API Regression (QA08-010 / QA08-012)

## Scope

Regression tests use actual Spring Boot HTTP handlers and isolated PostgreSQL 17 Testcontainers, synthetic vocabulary/media and temporary storage. No changes to production data, public API schemas, V1–V27 migrations or publication policy.

| QA ID | Added coverage |
|---|---|
| T0817 | Public search, word and character HTTP requests with %, _, injection-shaped literal input, NUL and LF; legitimate query still works and is release scoped. |
| T0818 | Three HTTP pages of equal-score vocabulary, repeat traversal, exact total with a stable word in two releases, out-of-range page, release scope. Existing R02 JDBC oracle remains. |
| T0821 | Draft-only, pending, rejected, restricted, retired-only, archived and unknown media. Plain GET, exact/weak ETag and wildcard conditional GET must fail closed; active eligible media returns 200/304. Pending-rights on a previously linked asset is a test-only DB state change, not a public API transition. |
| T0823 | Previously issued admin JWT after SUSPENDED and DELETED (actual database status enum; INACTIVE is not a legal state). All seven admin release routes denied; no draft seal created. Production profile must have none of the seven handlers registered and reject actual requests. Existing anonymous/user authorization tests retained. |
| T0825 | INSERT, UPDATE, move release_id and DELETE on eight sealed membership/history tables. Compare original and destination row snapshots and expected SQLSTATE (P0001 guard or 23505 unique history key); append-only rights decision still possible. |
| T0829 / QA08-012 | Validate successful real HTTP responses for 11 public catalog routes and seven release admin operations against checked-in OpenAPI 3.0 schemas. Validate representative problem responses, MP3 bytes and media content type, stroke JSON and ETag/304 no body. Existing route/Postman parity remains. |

The test-only OpenApiResponseAssertions resolves local component refs and allOf, required/nullable fields, scalar types, array item schemas, enum, numeric/string/array bounds, pattern and common formats. Unsupported schema keywords/formats fail. This is a deliberately bounded OpenAPI 3.0 response-schema validator, not a general-purpose implementation of every OpenAPI feature. Negative validator tests show missing fields, wrong types, limits and unresolved references are rejected. Coverage is the 18 specified success operations and representative errors; not every HTTP error, binary MIME or request schema.

## Python hygiene

Existing whole-tree Ruff lint and format checks are retained. CI additionally checks each tracked Python file under data-pipeline, including files accidentally committed under ignored paths. No blanket per-file noqa or exclusion. .gitignore reserves data-pipeline/.local-tools/ for personal scripts; tracked product source remains checked.

QA observed two untracked Windows files review_strokes.py and review_strokes_batch.py. They are not present on GitHub, so they cannot be edited or moved remotely. Preserve them locally before running whole-tree checks. From repository root in PowerShell:

```powershell
Set-Location D:\Lao-Ban-Learning\data-pipeline
$local = Join-Path ".local-tools" (Get-Date -Format "yyyyMMdd-HHmmssfff")
New-Item -ItemType Directory -Path $local -ErrorAction Stop | Out-Null
foreach ($name in @("review_strokes.py", "review_strokes_batch.py")) {
    if (Test-Path -LiteralPath $name) {
        Move-Item -LiteralPath $name -Destination $local -ErrorAction Stop
    }
}
.\.venv\Scripts\python.exe -m ruff check .
.\.venv\Scripts\python.exe -m ruff format --check .
.\.venv\Scripts\python.exe -m unittest discover -s tests -v
git status --short
```

Do not remove these files or add them to source without checking content, credentials and license. Moving may affect scripts that use relative paths; run from the original pipeline working directory or adjust their local paths as needed.

## Verification

Run from backend: `mvn -B "-Dtest=ReleaseSecurityRegressionTest,ReleaseApiSchemaTest,CatalogProductionTest,ContentApiContractTest" test` and `mvn -B clean verify`. Existing strict formatting and CI checks remain enabled.

R05 follow-up: on 3b00b40, 12/14 concurrency tests passed (including real worker execute); two cross-level fixture creations failed with HTTP 409 "Level code or order already exists". d9d4518 assigns distinct sortOrder values in the same curriculum; no assertions relaxed. CI on exact final R06 HEAD and independent QA are required before findings close. T0826/T0827/T0830 remain outstanding performance/UAT gates.
