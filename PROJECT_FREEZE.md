# JARVIS AI — Official Project Freeze

**PROJECT STATUS:** `FROZEN`  
**DEVELOPMENT:** `PAUSED`  
**DATA:** `PRESERVED`  
**DEPLOYMENT:** `UNCHANGED`  
**RESUMPTION:** `AVAILABLE`  
**Freeze Date:** `2026-12-25` (UTC)

> This document contains **no API keys, passwords, tokens, connection strings, or secrets**. All sensitive credentials remain exclusively in Render Environment Variables and GitHub Actions Secrets.

---

## 1. Project Overview
JARVIS AI is a multi-user AI assistant and Android local device-control agent built for **realme Pad 2 (Android 14)** and any Android phone/tablet. It combines a FastAPI backend (with Gemini AI, real Gemini Vision, tool calling, RBAC Admin Console, and Neon PostgreSQL persistence) with a native Kotlin + Jetpack Compose Android app featuring a dark Liquid Glass UI.

---

## 2. Current Architecture
- **Android Companion (`android-companion/`)**: Kotlin + Jetpack Compose + Material 3, animated Liquid Glass UI, local-first storage (chats, Projects, Memories, UI preferences), zero-pairing direct local device execution (`AndroidDeviceExecutor`, `ScreenAgentRunner`, `JarvisAccessibilityService`, `JarvisTileService`), optional BYOK API Key Manager (Android Keystore encrypted).
- **Backend API (`backend/`)**: FastAPI + Uvicorn, provider-neutral AI engine (Gemini active), real Gemini Vision (`/api/vision/analyze`), multi-step screen planner (`/api/agent/step`), SSE streaming chat (`/api/chat/stream`) with direct `device_action` forwarding, RBAC-protected Admin Console (`/admin` + `/api/admin/*`), rate limiting, daily free quota (`25/day` per IP, bypassed with BYOK), and usage telemetry.
- **Database**: **Neon PostgreSQL** (`psycopg[binary]>=3.2.0` via `DATABASE_URL`) in production, with automatic **SQLite** fallback for local development and unit tests.
- **CI/CD**: GitHub Actions (`.github/workflows/build-android.yml`) runs unit tests and builds a **signed, R8-shrunk release APK** using a persistent keystore stored in GitHub Secrets, publishing directly to GitHub Releases.

---

## 3. Repository Information
- **Repository (single public repo):** `https://github.com/Shivamthecoder16/jarvis-ai`
- **Default branch:** `main`
- **Frozen code commit SHA:** `2289ef907bc4fa91d01f360def9c7589abb01b7f`
- **Freeze snapshot tag:** `freeze-2026-12-25`
- **Former second repo (`jarvis-companion-releases`):** Consolidated into `jarvis-ai` and deleted after user confirmation.

---

## 4. Backend Information
- **Entry point:** `backend/app/main.py` (`uvicorn app.main:app --app-dir backend --host 0.0.0.0 --port $PORT`)
- **Key modules:**
  - `backend/app/database.py` — 24-table schema, idempotent migrations (`users.role`, `model_configs`, `usage_records`), Postgres/SQLite abstraction
  - `backend/app/pg_driver.py` — PostgreSQL (`psycopg` v3) compatibility wrapper with `RETURNING id` (`lastrowid`) and DDL comment stripping
  - `backend/app/auth.py` — Multi-user accounts, password hashing, sessions, device tokens, isolation
  - `backend/app/admin.py` — RBAC-protected `AdminService` and `/api/admin/*` endpoints (no superuser backdoor)
  - `backend/app/agent/screen_loop.py` — Observe → Think → Act → Verify Android screen planner
  - `backend/app/agent/multimodal.py` — Real Gemini Vision (`analyze_image_with_gemini`)
  - `backend/app/agent/reasoning.py` — LLM tool-calling engine + optional `memory_context`
  - `backend/app/agent/safety_policy.py` — Hard code-level blocks (banking, UPI, OTP, passwords)
  - `backend/app/security_middleware.py` — Rate limits, daily free AI quota, security headers
  - `backend/app/devices.py` — Device pairing endpoints & WebSocket hub (preserved server-side)
- **Test suite:** `backend/tests/` — **92/92 unit tests passing** at freeze time.

---

## 5. Frontend Information
- **Public API status page:** `backend/app/static/index.html` (`/`) — Minimal dark page linking to `/api/health` and the public APK release.
- **Admin Console:** `backend/app/static/admin.html` (`/admin`) — Dark Liquid Glass UI with real Admin sign-in, one-time first-admin bootstrap, and 10 live-data pages:
  1. Overview
  2. Users (suspend/activate)
  3. Devices (online/offline, revoke)
  4. AI Models (Add / Set Default / Delete, masked credential status)
  5. Agent Monitoring (tasks, approvals, safe cancel)
  6. Tool Registry (schema, risk level, invocation & error counts)
  7. Usage Analytics (requests, errors, avg latency)
  8. System Health (FastAPI, DB latency, WS hub, AI provider)
  9. Audit Logs
  10. Settings

---

## 6. Database Information
- **Production provider:** Neon PostgreSQL (AWS Asia Pacific 1 — Singapore)
- **Neon project ID:** `snowy-block-27442287`
- **Neon organization ID:** `org-weathered-moon-04332517`
- **Schema tables (24 total):** `messages`, `runs`, `tool_invocations`, `approvals`, `memories`, `notes`, `tasks`, `settings`, `tool_configs`, `pairing_codes`, `devices`, `agent_goals`, `agent_steps`, `users`, `sessions`, `auth_tokens`, `device_tokens`, `conversations`, `api_credentials`, `agent_tasks`, `activity_logs`, `user_devices`, `model_configs`, `usage_records`.
- **Backup location (DDL schema only, zero secrets):** `backups/schema-freeze-2026-12-25.sql`
- **Note on live Neon data backup:** This environment does not hold the production `DATABASE_URL` secret. To snapshot live rows, open **Neon Console → `snowy-block-27442287` → Branches → Create Branch** (name it `freeze-2026-12-25`) — takes 1 click with zero downtime.

---

## 7. Android Companion Information
- **Package ID:** `com.jarvis.companion`
- **Target device:** realme Pad 2 (Android 14)
- **Min / Target / Compile SDK:** `26` / `34` / `34`
- **Latest CI build:** Run `51798330684` (**success**, commit `2289ef9`)
- **Latest Release APK (signed, R8-shrunk, `2.37 MB`):**
  `https://github.com/Shivamthecoder16/jarvis-ai/releases/download/latest/jarvis-companion-release.apk`
- **Previous Debug APK (kept on release page, `17.9 MB`):**
  `https://github.com/Shivamthecoder16/jarvis-ai/releases/download/latest/jarvis-companion-debug.apk`
- **Signing:** Persistent RSA-2048 keystore stored exclusively in GitHub Actions Secrets (`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`). `versionCode` auto-increments from `GITHUB_RUN_NUMBER`.

---

## 8. Deployment Information
- **Active backend (Render Free Tier, Singapore):** `https://jarvis-ai-api-atws.onrender.com`
  - Service ID: `srv-dcmf476i0phs738aisk0`
  - Blueprint: `render.yaml`
  - Environment variables (stored in Render Dashboard only, **not** in repo): `GEMINI_API_KEY`, `DATABASE_URL`
  - Health check: `https://jarvis-ai-api-atws.onrender.com/api/health`
  - Admin Console: `https://jarvis-ai-api-atws.onrender.com/admin`
- **Former Google Cloud Run deployment:** `jarvis-ai` (`asia-south1`, project `steadfast-apogee-wdrm3`) was permanently deleted earlier upon user confirmation (`"Yes delete"`), since the app moved to Render + Neon.

---

## 9. Completed Features
- Dark Liquid Glass UI (seamless animated aurora background, frosted surfaces, responsive tablet/phone layouts, reduced-motion support)
- Real Chat Mode with Gemini SSE streaming, markdown/code, Stop/Regenerate, and local conversation history (search/rename/delete)
- Real Gemini Vision image analysis + file attachment analysis (saved locally)
- Direct local YouTube search (`open youtube and search for ...`) and Google search
- Zero-pairing direct local app launch, Settings launch, safe Phone dialer (`ACTION_DIAL`), and `device_action` SSE forwarding in Chat Mode
- Multi-step Agent Mode (`ScreenAgentRunner` + `/api/agent/step`) with Observe → Think → Act → Verify loop, Accessibility actions, hard safety blocks (banking/UPI/OTP/passwords), and Allow/Cancel confirmation dialogs
- Local Agent goal controls (`Replan & Retry`, `Stop`, `Step`)
- Persistent on-device **Memories** (used in both Chat Mode and Agent Mode) and **Projects**
- Persistent UI preferences (`Dark Mode`, `Reduce Motion`, `Speak Replies`, last selected AI model)
- Voice input (`RecognizerIntent`) and spoken replies (`VoiceTtsHelper` TTS toggle)
- Android Quick Settings Tile (`JarvisTileService`)
- Custom app logo and persistent signed **R8-shrunk release APK (`2.37 MB`)**
- Backend 2.0 RBAC Admin Console (`/admin`) with 10 real-data pages & AI model CRUD
- Live **Neon PostgreSQL** persistence with automatic table creation
- Rate limiting, daily free AI quota (`25/day` per IP, bypassed with BYOK), and security headers
- Single public GitHub repo (`Shivamthecoder16/jarvis-ai`) with automated CI APK releases

---

## 10. Unfinished Features
- Optional cloud sync of local Android chats, Projects, and Memories to signed-in Neon accounts
- External image-generation and video-generation provider integration (currently reports unavailable honestly)
- Upgraded live web search provider (currently uses DuckDuckGo Instant Answer fallback)
- Home Screen widget / floating overlay bubble

---

## 11. Known Bugs and Limitations
- **Render Free Tier cold starts:** Sleeps after ~15 min of inactivity; the first request can take 30–50 seconds to wake up.
- **Physical-device QA pending for latest changes:** Release APK (`2.37 MB`, run `51798330684`) has passed CI unit tests and R8 build, but Accessibility multi-step taps/types, Gemini Vision, TTS, and persisted toggles have not yet been verified on the physical realme Pad 2.
- **Legacy unused files kept for safety:** `DashboardScreen.kt` and `PairDeviceScreen.kt` remain wired to secondary routes so existing pairing architecture stays intact.

---

## 12. Exact Instructions to Resume Development
1. Clone the repository:
   ```bash
   git clone https://github.com/Shivamthecoder16/jarvis-ai.git
   cd jarvis-ai
   git checkout main
   ```
   To inspect or restore the exact frozen snapshot:
   ```bash
   git checkout freeze-2026-12-25
   ```
2. **Backend local setup & tests:**
   ```bash
   pip install -r backend/requirements.txt
   python3 -m unittest discover -s backend/tests -v
   uvicorn app.main:app --app-dir backend --host 0.0.0.0 --port 8000
   ```
3. **Android build:** Trigger the **Build JARVIS Companion APK** workflow in GitHub Actions (or push changes under `android-companion/`). All signing secrets are already configured in GitHub Secrets.
4. **Live database:** Neon project `snowy-block-27442287` stays preserved independently of Render. Verify `/admin` → **System Health** shows `postgresql · Persistent Cloud`.
5. **Restore schema if needed:** Apply `backups/schema-freeze-2026-12-25.sql` to a fresh database (contains DDL only, zero secrets).
