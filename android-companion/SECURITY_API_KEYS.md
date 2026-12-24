# JARVIS Companion — API Key Manager Security Documentation

## Storage Architecture
- **Encrypted Credentials (`jarvis_provider_credentials_enc`)**: Stored in app-private storage via `EncryptedSharedPreferences` backed by **Android Keystore (`MasterKey.KeyScheme.AES256_GCM`)**.
  - Preference keys encrypted with `AES256_SIV`.
  - Preference values encrypted with `AES256_GCM`.
- **Non-Secret Model Selection (`jarvis_provider_model_prefs`)**: Stored in a separate private `SharedPreferences` file so changing models never touches encrypted API credentials.
- **Persistence Guarantee**: Credentials survive app restarts and normal app updates. They are **not permanent** — uninstalling the app, clearing app storage, or performing a device factory reset permanently removes them.

## Data-Exposure Protections
- **Scoped Screenshot Protection**: Sensitive screens (`ApiKeyManagerScreen` and `PairDeviceScreen`) apply `WindowManager.LayoutParams.FLAG_SECURE` via `SecureScreenEffect()` only while displayed, preventing screenshots/recording of API keys and pairing codes while allowing normal screenshots on Home, Chat, Agent, Settings, and conversation history.
- **No Cloud Backups**: `android:allowBackup="false"` and `android:fullBackupContent="false"` in `AndroidManifest.xml`.
- **No Cleartext Traffic**: `android:usesCleartextTraffic="false"` (HTTPS/WSS enforced).
- **Masked Display Only**: `ApiKeyValidator.mask()` displays only the first 4 and last 4 characters of saved keys (`AIza••••••••9x2F`).
- **No Logging / Crash Reports / Notifications**: Raw keys are never passed to `Log.*`, notifications, or analytics.
- **Zero Backend Transmission in Phase 1**: Keys are **never** sent to the JARVIS cloud backend or embedded in frontend JavaScript.

## Honest Connection States
| State | Meaning |
| --- | --- |
| `NOT_CONFIGURED` | No valid API key saved for this provider. |
| `CONFIGURED` | Key is encrypted locally (or provider needs no key), but not verified online. |
| `UNAVAILABLE` | External AI verification is disabled in Phase 1 (key was not sent or verified). |
| `CONNECTED` | Reserved exclusively for after a real, permitted live connection test succeeds. |

## Verification Note
- Kotlin source files and JUnit tests (`ApiKeyManagerSecurityTest.kt`) are included in this project.
- Because outbound Maven / Google Maven access is blocked inside the sandbox VM, run `gradle test assembleDebug` via the provided GitHub Actions workflow (`.github/workflows/build-android.yml`) or Android Studio to compile and execute the JUnit suite.
