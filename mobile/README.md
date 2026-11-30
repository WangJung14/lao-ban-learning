# Mobile
Node 22.13+, npm install, copy .env.example to .env, npm run typecheck, npm run lint. SDK 54 requires a compatible development build (npm run android with Android Studio/SDK; npm run ios on macOS with Xcode). npm start starts Metro. Do not assume current Expo Go supports SDK 54.
Android emulator API host: 10.0.2.2. iOS simulator: localhost. Physical device: LAN IP of PC and explicitly configure BACKEND_BIND=0.0.0.0 in deploy/.env on trusted private network; restrict firewall; no public exposure. Use HTTPS outside local testing. The screen only verifies API/SQLite/SecureStore; no login/learning implementation.

Expo Asset is pinned to SDK 54.0.38's expected 12.0.14 baseline (including transitive consumers) to prevent Metro from resolving an incompatible SDK asset module. After pulling, run npm install; if an old node_modules persists, reinstall dependencies. Keep Android export in CI.
