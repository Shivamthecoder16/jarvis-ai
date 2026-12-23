# JARVIS AI — Personal Autonomous Assistant

JARVIS AI is a modular, local-first personal autonomous assistant with a **Python + FastAPI** backend, **SQLite** persistent storage, **React + TypeScript** tablet-responsive frontend, **3-tier permission gating**, and honest **Demo Mode** when no external LLM API key is configured.

## Key Features

- **Modular Agent Architecture**: Reasoning engine, Task planner, Tool registry, Memory manager, Permission manager, Execution engine, and Error recovery system.
- **Initial Tools**:
  - `calculator` (Safe AST-based math evaluator — `LOW` risk)
  - `datetime` (Timezone-aware date/time & date math — `LOW` risk)
  - `notes_*` (List/search `LOW`, create/update `MEDIUM`, delete `HIGH`)
  - `tasks_*` (List `LOW`, create/update/complete `MEDIUM`, delete `HIGH`)
  - `web_research` (DuckDuckGo Instant Answer lookup with honest offline simulated fallback — `LOW` risk)
  - `file_analysis` (Safe analysis for `.txt`, `.md`, `.json`, `.csv`, `.py`, `.ts`, `.js`, etc. — `LOW` risk)
- **3-Tier Autonomy & Permissions**:
  - **LOW RISK**: Automatically executes reversible read/compute tasks.
  - **MEDIUM RISK**: Queues a preview and requires user approval before executing.
  - **HIGH RISK**: Requires explicit confirmation (`confirm_high_risk=true`) before executing.
  - Every tool invocation (auto, queued, approved, rejected, failed, retried) is logged in SQLite.
- **Persistent Memory**: Preferences, conversation summaries, saved notes, and completed tasks (full CRUD).
- **Voice Interface**: Browser Web Speech API for speech-to-text input and spoken responses (with clean fallback when unsupported).
- **Honest Demo Mode**: Clearly displays when AI reasoning/planning is simulated locally without an external API key. All local tools, persistence, and permission controls work for real.

## Quick Start

### 1. Environment Configuration
Copy `.env.example` to `.env` if you want to connect an optional AI provider:
```bash
cp .env.example .env
```
Supported providers:
- `JARVIS_PROVIDER=demo` (default — no API key required)
- `JARVIS_PROVIDER=openai` (requires `OPENAI_API_KEY`)
- `JARVIS_PROVIDER=gemini` (requires `GEMINI_API_KEY`)

### 2. Run Backend (FastAPI)
```bash
cd backend
python3 -m uvicorn app.main:app --host 0.0.0.0 --port 8000 --reload
```
If installing in a fresh virtual environment:
```bash
python3 -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt
```

### 3. Run Frontend (React + TypeScript + Vite)
```bash
cd frontend
npm install
npm run dev
```
Open `http://localhost:5173` (or build with `npm run build` and FastAPI will serve `frontend/dist` directly on `http://localhost:8000`).

### 4. Run Automated Tests
```bash
cd backend
python3 -m unittest discover -s tests -v
```
