<div align="center">

# JARVIS Phone

**Native Android Default Dialer, Call Screener, Hardware Call Recorder & Two-Way Voice Bridge for JARVIS AI Assistant**

[![Android](https://img.shields.io/badge/Android-7.0%2B%20(API%2024--36)-2E8B57?style=for-the-badge&logo=android&logoColor=white)](../../releases/latest)
[![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-D96B43?style=for-the-badge&logo=kotlin&logoColor=white)](../../releases/latest)
[![Package](https://img.shields.io/badge/Package-com.rupam.jarvis.phone-23211E?style=for-the-badge)](../../releases/latest)

<br />

[![Download Latest APK](https://img.shields.io/badge/Download_Latest_APK-JARVIS--Phone--latest.apk-D96B43?style=for-the-badge&logo=android&logoColor=white)](../../releases/latest/download/JARVIS-Phone-latest.apk)
&nbsp;
[![View Release Notes](https://img.shields.io/badge/Release_Notes_%26_SHA--256-Latest-23211E?style=for-the-badge&logo=github&logoColor=white)](../../releases/latest)

</div>

---

## Download & Install (Android)

Every update pushed to this repository automatically builds, runs unit tests, and publishes a single ready-to-install Release APK.

1. Tap **[Download Latest APK](../../releases/latest/download/JARVIS-Phone-latest.apk)** (or open the **[Releases](../../releases/latest)** page) from your Android phone.
2. Open `JARVIS-Phone-latest.apk` and grant browser install permission if prompted.
3. Launch **JARVIS Phone**, set it as your **Default Phone App**, and tap **Sync Device Contacts / Call Log** to import your existing directory.

> **Upgrading smoothly:** Every push to your default branch (or manual **Run workflow** in the Actions tab) automatically builds, signs, and publishes `JARVIS-Phone-latest.apk` to **Releases → Latest** and as a 30-day workflow artifact. If publishing to Releases is ever blocked on a new repository, enable **Settings → Actions → General → Workflow permissions → Read and write permissions**. You can also configure optional permanent signing secrets (`KEYSTORE_BASE64`, `STORE_PASSWORD`, `KEY_PASSWORD`) under **Settings → Secrets and variables → Actions**.

---

## Key Features

- **Authentic Google Phone Dialer Experience**
  - **Favorites & Frequents**: Two-column speed-dial grid with automatic most-called caller ranking.
  - **Smart Grouped Recents**: Today / Yesterday / Earlier sections, consecutive call collapsing, filter chips, and an expandable action tray (Call, SMS, Edit before call, Copy, Contact profile, Block/Unblock, Delete).
  - **A–Z Contacts Directory**: Sticky alphabet headers, right-edge quick-jump rail, live system `ContentObserver` sync, Contact Detail profile sheet, and contact editor.
  - **Adaptive T9 Smart Dialpad**: Predictive contact matching, DTMF keypad tone synthesis, and responsive sizing from compact `320dp` phones to foldables and tablets.
- **Native Hardware & Multi-SIM Adaptation**
  - Live `SubscriptionManager` and `TelecomManager` profiling detects Single-SIM, Dual-SIM, eSIM, carrier names, voicemail numbers, country dial formatting, and device manufacturer automatically—zero hardcoded carriers or placeholder entries.
  - Full Google Phone settings tree: Display Options (**Warm Cotton Light**, **Warm Obsidian Dark**, **Follow System**), Sort Order & Name Format, Sounds & Vibration, editable Quick Responses, Calling Accounts, Voicemail override, Hearing Aid Compatibility / TTY, Assisted Dialing, Caller ID TTS Announcement, and **Flip to Silence**.
- **Native In-Call Engine & Hardware Recorder**
  - Full-screen lock-screen call handling (`InCallService`), `NotificationCompat.CallStyle` ongoing call controls, proximity sensor screen-off wake lock, multi-route audio switching (Earpiece, Speaker, Wired Headset, Bluetooth), and real multi-call Hold, Swap, and Conference Merge.
  - Non-root hardware call recording in genuine **M4A (AAC)** or **16-bit PCM WAV** with a built-in **Recordings Vault** featuring real file-extracted acoustic waveforms, scrubbable playback, speed control, and share support.
  - Hardcoded emergency number safety bypass (`112`, `100`, `101`, `102`, `108`, `911`) that always routes straight to the human voice line.
- **JARVIS Voice Bridge (Two-Way AIDL + Broadcast IPC)**
  - Exported service action: `com.rupam.jarvis.phone.ACTION_JARVIS_BRIDGE`
  - AIDL contracts: `com.rupam.jarvis.bridge.IJarvisPhoneBridge` & `com.rupam.jarvis.bridge.IJarvisBridgeCallback`
  - Keystore-agnostic pairing via configurable Shared Pairing Token (auto-trust verified token clients or pin a specific package ID).
  - Auto-Answer Failsafe Handshake (configurable ring delay + `800ms` readiness timeout) and one-tap **Transfer to JARVIS** / **Take Over Call** during active calls.

---

## Visual Language

Built to match the **JARVIS AI Assistant** ecosystem while keeping Google Phone's everyday clarity:

- **Surfaces**: Clean flat Material 3 tonal surfaces with hairline borders in **Warm Cotton Light** (`#F6F3EE` / `#FAF8F5`) and **Warm Obsidian OLED Dark** (`#141210` / `#221E1B`).
- **Controls**: Matte **3D Warm Cotton** tactile finish on action pills, circular controls, Dialpad FAB, and numeric keys with spring press response, haptic feedback, and Material ripples.
- **Accents**: Warm Terracotta (`#D96B43`), Deep Forest Emerald (`#2E8B57`), and Soft Amber (`#E5A93C`).
- **Typography**: Locally bundled **Plus Jakarta Sans** + **JetBrains Mono**.
- **App Icon**: Handcrafted geometric Android Adaptive Vector Icon with Android 13+ Material You monochrome theming.

---

## Building Locally

### Prerequisites
- JDK 21
- Android SDK Platform 36 / 36.1 & Build-Tools `36.0.0`
- Gradle `9.3.1`

### Commands

```bash
# Run unit tests
gradle :app:testDebugUnitTest --tests com.example.ExampleUnitTest

# Build Release APK
gradle :app:assembleRelease
```

The compiled APK is generated at `app/build/outputs/apk/release/app-release.apk`.

---

## Optional Permanent Release Signing (GitHub Secrets)

Out of the box, GitHub Actions generates a fallback keystore so every build succeeds immediately. To sign every published `JARVIS-Phone-latest.apk` with your own permanent Android release key:

1. Encode your `.jks` keystore (with key alias `upload`) to Base64:
   ```bash
   base64 -w 0 my-upload-key.jks
   ```
2. Add three secrets in **Repository Settings → Secrets and variables → Actions**:
   - `KEYSTORE_BASE64` — Base64 output from Step 1
   - `STORE_PASSWORD` — Keystore password
   - `KEY_PASSWORD` — Key password for alias `upload`

---

## Changelog & Feedback

- See **[CHANGELOG.md](CHANGELOG.md)** for full release history.
- Found a bug or want to request a feature? Open an issue using the repository **[Issue Templates](../../issues/new/choose)**.
