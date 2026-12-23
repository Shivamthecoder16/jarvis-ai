# JARVIS Companion (Android 14 / realme Pad 2)

Native **Kotlin + Jetpack Compose + Material 3** companion app for JARVIS AI (Phase 1A + 1B).

## Security Scope (Phase 1A + 1B)
- **ONLY** `INTERNET` and `ACCESS_NETWORK_STATE` permissions.
- Enforces **HTTPS / WSS** (`usesCleartextTraffic="false"`).
- Stores paired device tokens in **EncryptedSharedPreferences** backed by **Android Keystore (`AES256_GCM`)**.
- `allowBackup="false"` prevents token leakage to cloud backups.
- Zero server secrets or AI API keys in the APK.
- **No** `AccessibilityService`, screen capture, or device-control actions.

## Screens
1. **Welcome** — Security boundaries and pairing entry.
2. **Pair Device** — HTTPS backend URL + one-time 8-char code + device display name.
3. **Connection Dashboard** — Live WebSocket state, heartbeat telemetry, manual heartbeat/reconnect, token verification.
4. **Device Information** — Hardware details and server binding status.
5. **Settings** — Heartbeat interval slider, auto-reconnect toggle, and **Revoke & Unpair**.

## Build an APK Without a PC (GitHub Actions)
1. Upload `/home/antigravity/jarvis-ai` to a GitHub repository.
2. Place `.github/workflows/build-android.yml` at the **repository root** (`.github/workflows/build-android.yml`).
3. Open the **Actions** tab on GitHub → run **Build JARVIS Companion APK**.
4. Download `jarvis-companion-debug-apk` from the workflow artifacts on your realme Pad 2, unzip it, and install `app-debug.apk`.
