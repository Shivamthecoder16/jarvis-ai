# JARVIS Universal Assistant Activation

This document covers the architecture, supported activation methods, OEM compatibility, security/privacy guarantees, troubleshooting, and real-device test checklist for JARVIS Universal Assistant Activation on Android 10+.

## Architecture Overview

| Component | Path | Responsibility |
| --- | --- | --- |
| Models & Compatibility | `activation/ActivationModels.kt` | Pure-Kotlin OEM matrix, status evaluator, debounce guard, fallback picker |
| Activation Manager | `activation/ActivationManager.kt` | Centralized runtime detector for Android version, OEM, tablet/phone, nav mode, permissions, role status, bubble control, Quick Tile refresh, and safe Settings launchers |
| Default Assistant Stack | `assistant/JarvisVoiceInteractionService.kt`, `JarvisVoiceInteractionSessionService.kt`, `JarvisVoiceInteractionSession.kt`, `JarvisRecognitionService.kt`, `res/xml/jarvis_voice_interaction.xml` | Official Android `VoiceInteractionService` integration |
| Quick Settings Tile | `quick/JarvisTileService.kt` | One-tap Screen Intelligence launcher reflecting live active/inactive state |
| Accessibility Shortcut | `agent/JarvisAccessibilityService.kt`, `res/xml/jarvis_accessibility_service.xml` | Optional system Accessibility button callback (never auto-enabled; blocks banking/UPI/OTP/password screens) |
| Floating Bubble | `bubble/FloatingBubbleService.kt` | Optional draggable glass orb using `TYPE_APPLICATION_OVERLAY` + `foregroundServiceType="specialUse"` |
| Screen Intelligence | `screenintel/ScreenIntelligenceActivity.kt`, `ScreenCaptureService.kt`, `ScreenIntelligenceModels.kt` | Official one-shot `MediaProjection` capture, animated edge glow, Rectangle/Circle/Freeform selection, liquid-glass Ask JARVIS panel, voice input, real Gemini Vision + follow-ups |
| Settings & Onboarding | `ui/screens/AssistantActivationScreen.kt` | Plain-English setup, compatibility card, Test button, permission overview, troubleshooting |

## Supported Activation Methods

| Method | Android Support | Notes |
| --- | --- | --- |
| **Default Digital Assistant** | Android 10+ (`RoleManager.ROLE_ASSISTANT`) | Official system role; user selects JARVIS in Default Apps |
| **Long-Press Home Button** | Three-button / two-button navigation | Works automatically when JARVIS is the Default Digital Assistant |
| **Corner-Swipe Gesture** | Gesture navigation | Works when JARVIS is the Default Digital Assistant and OEM allows third-party assistant gestures |
| **Quick Settings Tile** | Android 7+ (API 24+) | Most reliable cross-manufacturer shortcut; shows live Active/Ready state |
| **Accessibility Shortcut** | Android 8+ (API 26+) | Optional system button/volume shortcut; never enabled automatically |
| **Floating Activation Bubble** | Android 8+ (with `SYSTEM_ALERT_WINDOW`) | Optional draggable edge-snapping orb; can be hidden or disabled anytime |
| **Power Button Shortcut** | **Conditional / OEM-dependent** | Only works if the device OEM lets long-press Power launch the Default Digital Assistant. Never hijacked or bypassed. |

## Manufacturer Compatibility Matrix

| Manufacturer | Power Button | Gesture / Home | Bubble & Background Notes |
| --- | --- | --- | --- |
| **Google Pixel** | Conditional (`System > Gestures > Press and hold power button`) | Full when Default Assistant | Works cleanly once overlay permission is granted |
| **Samsung (One UI)** | Conditional (`Advanced features > Side button`) | Full when `Swipe for assistant` is on | Set Battery usage to **Unrestricted** to keep bubble alive |
| **OnePlus (OxygenOS)** | Conditional (`Additional settings > Power button`) | Full when Default Assistant | Allow auto-launch if OxygenOS stops the bubble |
| **realme (realme UI)** | Conditional (some builds lock to Google Assistant) | Quick Tile & Accessibility Shortcut recommended on realme Pad 2 | Disable **Auto optimize** for JARVIS if bubble pauses |
| **OPPO (ColorOS)** | Conditional (varies by version) | Depends on build | Enable **Allow background activity** |
| **Xiaomi / Redmi / POCO** | Conditional (regional ROMs may lock) | Depends on nav mode | Enable **Display pop-up windows in background** + **Autostart** |
| **Other / Generic** | Usually unsupported | Depends on ROM | Use Quick Settings Tile or Floating Bubble as fallback |

## Security & Privacy Guarantees

- **No secret screen capture:** Screen Intelligence uses Android's official `MediaProjection` consent dialog every session via a visible `mediaProjection` foreground service with a Stop action.
- **No hidden Accessibility monitoring:** `JarvisAccessibilityService` is off by default, never auto-enabled, and continues blocking banking, UPI, OTP, and password screens.
- **In-memory only:** Captured screenshots are processed in memory for the user's question and released when the overlay closes.
- **No hardware hijacking:** Power-button shortcuts are never intercepted via workarounds or protected APIs.
- **Instant Stop / Close:** Both the Screen Intelligence overlay and the foreground notification include immediate Stop/Close controls returning cleanly to the previous app.

## Troubleshooting

1. **Corner-swipe or Home long-press still opens Google:** Open `Settings > Apps > Default apps > Digital assistant app` and re-select **JARVIS**.
2. **Floating bubble closes after locking screen:** Set JARVIS battery mode to **Unrestricted** / disable Auto-optimize (especially on Samsung, realme, OPPO, OnePlus, and Xiaomi).
3. **Quick Settings tile doesn't appear:** Pull down twice from the top bar, tap **Edit** (pencil icon), and drag **Ask JARVIS** into your active tiles.
4. **MediaProjection consent appears each time:** This is required by Android 14 security rules for one-shot screen capture. JARVIS never bypasses it.

## Real-Device Test Checklist

- [ ] Install signed release APK on phone (Android 10–14) and tablet (realme Pad 2, Android 14, portrait & landscape).
- [ ] Open **Assistant Setup** from Sidebar or Settings; confirm device manufacturer, Android version, and navigation mode are detected accurately.
- [ ] Set JARVIS as **Default Digital Assistant** and verify long-press Home (3-button mode) and diagonal corner swipe (gesture mode).
- [ ] Add **Ask JARVIS** Quick Settings Tile, tap from another app, verify overlay opens and tile subtitle/state updates.
- [ ] Enable **Accessibility Shortcut** manually, trigger via system shortcut, verify Screen Intelligence opens.
- [ ] Grant overlay permission, enable **Floating Bubble**, drag/snap to both edges, rotate screen, tap to launch, and hide from notification.
- [ ] In **Screen Intelligence**, test Rectangle, Circle, and Freeform selection + text question + voice question + follow-up + Close returning to the previous app.
- [ ] Confirm Stop notification immediately terminates `ScreenCaptureService`.
