# JARVIS Companion (Android)

Native **Kotlin + Jetpack Compose + Material 3** Android companion app for **JARVIS AI** (Android 10+, phones & tablets including realme Pad 2).

## Features

- **Liquid Glass UI**: Translucent glass surfaces, animated flowing aurora ribbons, Dark/Light mode, and Reduce Motion mode.
- **Floating Glowing `Ask JARVIS` Overlay**: Bottom rounded pill bar (`+` | `Ask JARVIS` | Mic | Live/Send) with animated purple → magenta → blue → cyan glow floating over any app.
- **Universal Assistant Activation**:
  - **Default Digital Assistant** (`VoiceInteractionService`, `VoiceInteractionSessionService`, `RecognitionService`)
  - **Long-Press Home** (3-button navigation) & **Corner-Swipe Gesture** (gesture navigation)
  - **Quick Settings Tile** (`Ask JARVIS`) with live active/inactive state
  - **Accessibility Shortcut** (optional system button/volume shortcut)
  - **Floating Activation Bubble** (optional draggable edge-snapping orb)
  - **Power Button Compatibility** (honest OEM detection — only works when allowed by the manufacturer)
- **Screen Intelligence**: Official one-shot `MediaProjection` capture with **Rectangle, Circle, and Freeform** selection, text + voice input, real **Gemini Vision** analysis, and follow-up chat.
- **Chat Mode & Agent Mode**: Streaming SSE responses, direct Android intents (app launch, YouTube/Google search), **Observe → Think → Act → Verify** screen-control loop, **Speak Replies** TTS toggle, **Projects**, and **Local Memories**.
- **Assistant Setup & Diagnostics**: Plain-English onboarding, device/OEM compatibility detection, permission overview, activation testing, and troubleshooting tips.

## Permissions & Privacy

Each permission is requested only when you enable its feature:

| Permission | Purpose |
| --- | --- |
| `INTERNET`, `ACCESS_NETWORK_STATE` | Communicate with the JARVIS backend over HTTPS |
| `RECORD_AUDIO` | Optional voice input when tapping the Mic button |
| `SYSTEM_ALERT_WINDOW` | Optional user-enabled Floating Activation Bubble |
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_SPECIAL_USE` | Keeps the optional Floating Bubble running with a visible notification and Hide action |
| `FOREGROUND_SERVICE_MEDIA_PROJECTION` | Official one-shot Screen Intelligence capture (requires Android consent dialog every session) |
| `POST_NOTIFICATIONS` | Visible foreground indicators with instant **Stop** / **Hide** actions |
| `BIND_ACCESSIBILITY_SERVICE` | Optional user-enabled Accessibility Shortcut & armed Agent Mode actions (never auto-enabled; blocks banking, UPI, OTP, and password screens) |

Security guarantees:
- Enforces **HTTPS** (`usesCleartextTraffic="false"`).
- Stores credentials/keys in **EncryptedSharedPreferences** backed by **Android Keystore (`AES256_GCM`)**.
- `allowBackup="false"` prevents credential leakage to cloud backups.
- Zero server secrets or hardcoded AI API keys in the APK.

## Builds & Versioned Releases

GitHub Actions (`.github/workflows/build-android.yml`) automatically runs on every push to `main` touching `android-companion/`:
1. Runs JUnit unit tests (`testDebugUnitTest`).
2. Builds a **signed, R8-optimized release APK** (`assembleRelease`).
3. Publishes a new permanent versioned release (`v1.0.<run_number>`) on **[GitHub Releases](https://github.com/Shivamthecoder16/jarvis-ai/releases)** without overwriting older versions.

For OEM compatibility notes and a real-device testing checklist, see [`docs/UNIVERSAL_ASSISTANT_ACTIVATION.md`](../docs/UNIVERSAL_ASSISTANT_ACTIVATION.md).
