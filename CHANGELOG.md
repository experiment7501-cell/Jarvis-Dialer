# Changelog

All notable changes to **JARVIS Phone** (`com.rupam.jarvis.phone`) are documented in this file.

## [3.0] — Phase 3 Companion Upgrade, In-Place APK Update & Dual-Track Vault

### Telephony, In-Call & Zero Ghost-Call Architecture
- **Eliminated Ghost Calls via Triple-Guard Teardown**: Implemented deterministic `CallSessionRegistry` with atomic state machine, UUID + identityHash call tracking, dual AIDL + Broadcast disconnect broadcasts, and a 2-second Active-Call Reconciliation Watchdog.
- **Instant Manual Takeover (<150ms)**: Added 1-Tap Take Over button in `NativeInCallActivity` that signals JARVIS AI (`AI_TAKEOVER`), drops speakerphone safely, and restores the user's preferred route (Bluetooth/Earpiece).
- **Single-Owner Audio Hardware Protection**: Resolved MediaTek and HAL audio contention by preventing concurrent `AudioRecord` instances while `FULL_AI_ASSISTANT` owns active calls.

### Dual-Vault & Crash-Safe 16kHz WAV Engine
- **Crash-Safe Buffered WAV Recording**: Direct calls record in 16kHz 16-bit mono PCM WAV with incremental header finalization that survives abrupt OS process terminations.
- **Non-Destructive Dual-Vault Mirroring**: Seamlessly mirrors JARVIS AI assistant recordings into the local vault with full backward playback compatibility for legacy `.m4a` files.
- **Lifecycle-Safe Playback Controller**: Audio focus ducking, speed toggles (0.75x–2.0x), ±10s seeking, and audio route selection directly within the Recordings Vault.

### In-Place Update & CI/CD Fixes
- **Fixed In-Place App Update Block (`INSTALL_FAILED_VERSION_DOWNGRADE`)**: Replaced clock-sensitive versionCode with monotonic versioning (`50,000,000+` in CI, `20,000,000+` local), ensuring releases always exceed previous installed versions.
- **Unified Release Keystore Signing**: Ensured GitHub Actions workflow uses the persistent repository certificate (`debug.keystore` / `debug.keystore.base64`) unless custom `KEYSTORE_BASE64` is configured, preventing signature mismatch conflicts (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`).
- **Comprehensive Companion Unit Tests**: Integrated both `ExampleUnitTest` and `Phase3CompanionTest` into CI verification.

## [2.5] — Rolling GitHub Release Fix, Caller ID Accuracy & Native In-Call UI

### Release & CI/CD Fixes
- **Fixed Rolling `latest` GitHub Release Updates**: Updated `.github/workflows/build-apk.yml` to cleanly recreate the `latest` GitHub Release on every branch push (refreshing `published_at` to "just now" and updating the version title immediately), verify the `latest` tag SHA and exact APK byte size, and truthfully report keystore persistence in release notes.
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
