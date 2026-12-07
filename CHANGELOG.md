# Changelog

All notable changes to **JARVIS Phone** (`com.rupam.jarvis.phone`) are documented in this file.

## [2.5] — Rolling GitHub Release Fix, Caller ID Accuracy & Native In-Call UI

### Release & CI/CD Fixes
- **Fixed Rolling `latest` GitHub Release Updates**: Updated `.github/workflows/build-apk.yml` so every branch push (not only restricted default branches) compiles, signs, deletes stale release assets, replaces `JARVIS-Phone-latest.apk`, updates the `latest` tag safely even if annotated, enforces `make_latest: "true"` via the GitHub Releases API, and verifies both `/releases/latest` tag and exact APK byte size.
- **Fixed In-Place APK Updates & Keystore Signing**: Added monotonically increasing `autoVersionCode` (`2.5.<code>`) in `app/build.gradle.kts`, unified `debug.keystore` -> `my-upload-key.jks` import and custom secret alias normalization (`upload`), and verified every output APK with `apksigner`.
- **Fixed Git Push Blocker**: Updated `.gitignore` to exclude nested `build/`, `app/build/`, `.build-outputs/`, and `.aistudio/` artifacts so large local build outputs do not block GitHub pushes.

### App Fixes & Enhancements
- **Fixed Unknown & Shortcode Caller ID (`198` -> wrong contact)**: Replaced permissive `LIKE '%digits%'` matching with strict `PhoneNumberMatcher` + `ContactsContract.PhoneLookup` fallback and auto-repaired previously mislabeled call logs on startup.
- **Fixed Stuck Call Notification**: Added `CallNotificationDecisionEngine` and `FOREGROUND_SERVICE_TYPE_PHONE_CALL` lifecycle teardown so disconnected or answered calls clear cleanly from the notification shade.
- **Redesigned Native In-Call Interface**: Built the 3D Warm Cotton / Warm Obsidian `NativeInCallActivity` with always-visible **Let JARVIS Answer**, **Let JARVIS Talk**, and **Take Over Call** controls.

## [1.0.0] — Production Release

### Highlights
- **Handcrafted Vector Adaptive Icon**: Replaced all raster prototype artwork with a precision geometric Android Adaptive Vector Icon (`ic_launcher_foreground`, `ic_launcher_background`, Android 13+ `ic_launcher_monochrome`) and matching vector-rendered density PNGs.
- **Material 3 Google Phone Surfaces + 3D Warm Cotton Tactile Buttons**: Unified flat Material 3 tonal lists, headers, and bottom navigation with matte 3D Warm Cotton tactile finish pills, circular action controls, Dialpad FAB, and numeric keys across **Warm Cotton Light**, **Warm Obsidian Dark**, and **Follow System** themes.
- **Zero-Placeholder Production Architecture**: Removed all seeded contacts, fake call logs, synthetic audio files, hardcoded carrier/OEM strings, and loopback call simulators in favor of live Android `SubscriptionManager` / `TelecomManager` profiling and one-tap device contact & call log sync.
- **Strict Default Phone App Gating & Real Telecom Engine**: Enforced `ROLE_DIALER` before outgoing calls (while preserving emergency `ACTION_DIAL` access), added `NotificationCompat.CallStyle` active call notifications, eliminated audio-route feedback loops and timer resets, and wired real multi-call Hold, Swap, and Conference Merge.
- **Hardware M4A & 16-bit PCM WAV Recorder**: Implemented genuine `MediaRecorder` AAC/M4A and `AudioRecord` 16-bit PCM WAV recording with real acoustic waveform extraction in the Recordings Vault.
- **Automated GitHub Releases**: Added GitHub Actions CI/CD workflow that compiles, tests, and publishes a single ready-to-install `JARVIS-Phone-latest.apk` to the rolling `latest` GitHub Release on every push.
