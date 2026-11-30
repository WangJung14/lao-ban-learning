# 老板 · Lao Ban Learning

Vietnamese-first Chinese learning app for Android/iOS. Guest dictionary lookup; learning and exercises require an account. Offline FSRS, local progress, admin content management. Sprint 1 guest dictionary review build — not yet an installable release.

## Local setup (Windows PowerShell or equivalent)

Install Git, Docker Desktop, Node 22.13+, Java 21, Maven 3.9+, Python 3.11+, Android Studio (iOS native builds require macOS/Xcode). From repository root:

```powershell
Copy-Item deploy/.env.example deploy/.env
# Edit deploy/.env: set a local-only PostgreSQL password
docker compose --env-file deploy/.env -f deploy/docker-compose.yml up -d --build
docker compose --env-file deploy/.env -f deploy/docker-compose.yml logs -f backend
```

Local/test profiles seed 20 independent demo words; no real Hanzii data. After backend startup check http://127.0.0.1:8080/actuator/health and http://127.0.0.1:8080/api/v1/status. Swagger: http://127.0.0.1:8080/swagger-ui.html.

Admin in a separate terminal:
```powershell
cd admin-web
npm install
npm run dev
```
Open http://127.0.0.1:5173 and click Kiểm tra Backend.

Mobile (Android emulator):
```powershell
cd mobile
Copy-Item .env.example .env
npm install
npm run android
```
Use an SDK-compatible dev build, not necessarily latest Expo Go. See mobile/README.md for physical devices and iOS. Backend and DB bind to loopback by default; do not expose DB or local Swagger publicly.

Pipeline: cd data-pipeline; python -m pip install -e .; python -m unittest discover -s tests -v.

## Structure
backend (Spring Boot Java 21), mobile (Expo SQLite), admin-web (Vite React), data-pipeline (Python), contracts, deploy, docs.

## Sprint 1 demo
See [test guide](docs/sprint/SPRINT_1_TEST_GUIDE.md). Guest catalog lookup only; no real login or offline packs yet.

## Status
CI configured; check results on the draft PR. Lockfiles, Maven Wrapper, full original design docs, native smoke tests, FSRS/TTS/Hanzi Writer spikes and final acceptance still pending. No domain migrations or real HSK dataset committed. See [Sprint 0](docs/sprint/SPRINT_0.md), [Sprint 1 draft](docs/sprint/SPRINT_1.md), [decisions](docs/architecture/DECISIONS.md), [AGENTS](AGENTS.md).
