# JARVIS AI — Personal Autonomous Assistant & Android Companion

**JARVIS AI** is a futuristic **Liquid Glass** AI assistant created by **Shivam ([`@Shivamthecoder16`](https://github.com/Shivamthecoder16))**, combining a native **Kotlin + Jetpack Compose** Android app with a **FastAPI + Neon PostgreSQL** cloud backend and **Google Gemini** (text & vision).

> **Download the Android App:** Get the latest signed, R8-optimized release APK — and any previous version — from **[GitHub Releases](https://github.com/Shivamthecoder16/jarvis-ai/releases)**.

---

## Highlights

### Android Companion App (Android 10+, Phones & Tablets)
- **Liquid Glass Interface**: Deep dark aesthetic with translucent glass surfaces, animated flowing aurora ribbons, Dark/Light mode, Reduce Motion battery saver, and layouts tuned for both phones and tablets (including realme Pad 2).
- **Floating Glowing `Ask JARVIS` Overlay**: Gemini-inspired bottom pill bar (`+` | `Ask JARVIS` | Mic | Live/Send) with a soft animated purple → magenta → blue → cyan glow floating above the navigation bar.
- **Universal Assistant Activation**:
  - **Default Digital Assistant** (`VoiceInteractionService` + `RecognitionService`)
  - **Long-press Home** (3-button navigation) & **Corner-swipe gesture** (gesture navigation)
  - **Quick Settings Tile** (`Ask JARVIS`) with live active/inactive state
  - **Accessibility Shortcut** (optional, never auto-enabled)
  - **Floating Activation Bubble** (optional draggable edge-snapping orb)
  - **Power Button Shortcut** (supported only when the device OEM allows assigning the Default Digital Assistant — never hijacked)
- **Screen Intelligence**: Official one-shot `MediaProjection` capture with **Rectangle, Circle, and Freeform** region selection, text + voice questions, real **Gemini Vision** analysis, follow-up replies, and instant Stop/Close controls.
- **Chat Mode & Agent Mode**:
  - Real-time streaming AI chat (`SSE`), **Speak Replies** TTS toggle, **Projects**, and **Local Memories**.
  - Direct Android actions (app launches, YouTube/Google searches) and an **Observe → Think → Act → Verify** screen-control loop with user approval prompts and automatic blocking of banking, UPI, OTP, and password screens.
- **Assistant Setup & Onboarding**: Built-in **Assistant Setup** screen (accessible from the sidebar and **Settings**) with OEM detection, compatibility status, one-tap Test button, permission overview, and troubleshooting.

### Backend & Admin Platform
- **FastAPI + Neon PostgreSQL**: Production API hosted on Render (`https://jarvis-ai-api-atws.onrender.com`) with Neon PostgreSQL persistence (and local SQLite fallback for development).
- **Gemini AI & Vision**: Streaming chat, multimodal image/screen analysis, provider-neutral model registry, and optional BYOK (Bring Your Own Key) support.
- **Multi-User Auth & RBAC Admin Console**: Account isolation, role-based admin dashboard (`Users`, `Devices`, `AI Models`, `Agent Monitoring`, `Tool Registry`, `Usage Analytics`, `System Health`, `Audit Logs`), and encrypted secret handling.
- **3-Tier Approval System & Tools**: `LOW` (auto), `MEDIUM` (approval queued), and `HIGH` (explicit confirmation) gating across calculator, datetime, notes, tasks, web research, file analysis, and Android action tools.

---

## Architecture

| Layer | Technology | Path |
| --- | --- | --- |
| **Android App** | Kotlin, Jetpack Compose, Material 3, Android Keystore, MediaProjection, VoiceInteractionService | [`android-companion/`](android-companion/) |
| **Backend API** | Python, FastAPI, Uvicorn, Psycopg 3 | [`backend/`](backend/) |
| **Database** | Neon PostgreSQL (production) / SQLite (local dev) | `backend/app/database.py`, `backend/app/pg_driver.py` |
| **CI & Releases** | GitHub Actions (JDK 17, Gradle 8.8, R8 release signing) | [`.github/workflows/build-android.yml`](.github/workflows/build-android.yml) |
| **Docs** | Universal Assistant Activation & OEM matrix | [`docs/UNIVERSAL_ASSISTANT_ACTIVATION.md`](docs/UNIVERSAL_ASSISTANT_ACTIVATION.md) |

---

## Versioned Releases (Previous Versions Preserved)

Every build on `main` that updates `android-companion/` or `.github/workflows/build-android.yml` automatically:
1. Runs JUnit unit tests (`testDebugUnitTest`).
2. Compiles a **signed, R8-shrunk release APK** (`assembleRelease`).
3. Publishes a **new permanent GitHub Release** (`v1.0.<run_number>`) marked **Latest** — **without overwriting or deleting older versions**, so previous APKs always remain downloadable on the [Releases](https://github.com/Shivamthecoder16/jarvis-ai/releases) page.

---

## Privacy & Security

- **No secret screen capture**: Screen Intelligence always uses Android's official one-shot `MediaProjection` consent dialog and a visible foreground notification with an immediate **Stop** action.
- **No hidden Accessibility monitoring**: `JarvisAccessibilityService` is disabled by default, never auto-enabled, and blocks banking, UPI, OTP, and password screens.
- **Encrypted local storage**: Credentials and keys use `EncryptedSharedPreferences` backed by Android Keystore (`AES256_GCM`); `allowBackup="false"`.
- **No secrets in repo or APK**: API keys live on the backend environment or user-provided encrypted storage.

---

## Quick Start

### Option A — Install on Android
1. Open **[Releases](https://github.com/Shivamthecoder16/jarvis-ai/releases)** and download the latest `jarvis-companion-v1.0.*.apk`.
2. Install the APK on your Android 10+ phone or tablet.
3. Open **Assistant Setup** (from the sidebar or **Settings**) to enable your preferred activation methods.

### Option B — Run Backend Locally
```bash
cd backend
python3 -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt
python3 -m uvicorn app.main:app --host 0.0.0.0 --port 8000 --reload
```
Copy `.env.example` to `.env` and configure `GEMINI_API_KEY` (and optional `DATABASE_URL` for PostgreSQL). Without an API key, the backend runs honestly in **Demo Mode**.

### Run Backend Tests
```bash
cd backend
PYTHONPATH=. python3 -m unittest discover -s tests -v
```

---

## Documentation

- [Universal Assistant Activation & OEM Compatibility](docs/UNIVERSAL_ASSISTANT_ACTIVATION.md)
- [Android Companion README](android-companion/README.md)
