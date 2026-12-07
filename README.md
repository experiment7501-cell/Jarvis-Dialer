# JARVIS Phone (`com.rupam.jarvis.phone`)

**JARVIS Phone** is a standalone, production-ready Android Default Dialer, Call Screening, Motorola-Friendly Non-Root Call Recorder, and Two-Way AIDL Inter-App Bridge for **JARVIS AI Assistant**, designed in the signature **Warm Cotton & Sculpted 3D Clay** design system.

---

## 1. Design Language — "Warm Cotton & Sculpted 3D Clay"

- **Canvas Background**: Warm Cotton / Soft Ivory-Cream (`#F6F3EE` / `#EFEAE2`)
- **Surfaces & Cards**: Sculpted 3D Clay (`#FAF8F5`) with dual-bevel top-left warm white highlight (`#FFFFFF`) and bottom-right warm taupe drop shadow (`#D2C9BC`), rounded corners (`24dp–32dp`).
- **Tactile Controls**: Spring-animated 3D clay circular dialpad keys (`0–9, *, #`) and pill buttons with haptic feedback and DTMF synthesis.
- **Accents**:
  - **Warm Terracotta / Coral (`#D96B43`)**: Primary JARVIS AI actions, active tab pills, FAB, and Decline/End Call.
  - **Deep Forest Emerald (`#2E8B57`)**: Answer Call, Place Call, and Verified Bridge badges.
  - **Soft Amber (`#E5A93C`)**: Live Call Recording indicator, Hold state, and AI Takeover alerts.
  - **Warm Slate Charcoal (`#23211E`)**: High-contrast typography (`Plus Jakarta Sans` + `JetBrains Mono`).

---

## 2. 100% Native Kotlin Telecom Engine (`com.rupam.jarvis.phone`)

1. **`JarvisInCallService.kt` (`android.telecom.InCallService`)**:
   - Manages incoming, outgoing, holding, and 3-way merged conference calls via the Android Telecom API.
   - **Hardcoded Emergency Bypass**: Numbers `112, 100, 101, 102, 108, 911` always bypass JARVIS AI automation and connect directly to the human audio line.
2. **`JarvisCallScreeningService.kt` (`android.telecom.CallScreeningService`)**:
   - Intercepts incoming numbers prior to ringing, resolves contact names, enforces the local Room blocklist, and immediately notifies the JARVIS AI Bridge.
3. **`NativeInCallActivity.kt`**:
   - Launches in `<150ms` over locked screens (`showWhenLocked`, `turnScreenOn`) with proximity sensor screen-off wake lock (`PROXIMITY_SCREEN_OFF_WAKE_LOCK`) during earpiece calls.
   - **Incoming Call UI**: Caller medallion, resolved name, SIM slot badge, **Answer**, **Decline**, **Quick SMS Reply**, and **"🤖 Let JARVIS Answer"**.
   - **Active Call UI**: Live timer, **Mute**, **Keypad (DTMF)**, **Speaker / Audio Route Picker (Earpiece / Speaker / Bluetooth)**, **Record**, **Hold**, **Add Call / Swap / Merge**, and **End Call**.
   - **Live JARVIS AI Control Bar**:
     - Human call: **"🤖 Handover to JARVIS"** switches to Speakerphone and fires `onAiHandoverRequested()`.
     - AI-handled call: Prominent **"👤 Tap to Take Over Call"** banner fires `onUserManualTakeover(callId)` and switches audio back to Earpiece/Bluetooth in 1 tap.
4. **`CallRecorderEngine.kt` & `RecordingsContentProvider.kt`**:
   - Non-root Motorola-resilient audio source fallback chain: `VOICE_COMMUNICATION` $\rightarrow$ `VOICE_RECOGNITION` $\rightarrow$ `MIC`.
   - Saves `.m4a` (AAC) or `.wav` (16-bit PCM) files into `getExternalFilesDir("recordings")` and indexes metadata in Room (`JarvisPhoneDatabase`).
   - Exposes recordings via `content://com.rupam.jarvis.phone.recordings.provider/recordings` and `FileProvider`.

---

## 3. Two-Way Inter-App Bridge (`com.rupam.jarvis.bridge`)

- **Exported Service Action**: `com.rupam.jarvis.phone.ACTION_JARVIS_BRIDGE`
- **AIDL Interfaces**:
  - `com.rupam.jarvis.bridge.IJarvisPhoneBridge`
  - `com.rupam.jarvis.bridge.IJarvisBridgeCallback`
- **Keystore-Agnostic Security**: Authenticates bound clients via `registerClient(clientPackage, pairingToken, callback)` using a configurable Shared Pairing Token (default: `JARVIS_RUPAM_BRIDGE_2026`).
- **Auto-Answer Failsafe Handshake**:
  - Waits the configured ring delay (default `5s`), then queries `callback.isAiReadyForCall(callId, phoneNumber)` with an **800ms timeout**.
  - Answers + enables Speakerphone + starts recording **only** if `true` is returned within `800ms`; otherwise continues normal ringing so no call is ever dropped.
