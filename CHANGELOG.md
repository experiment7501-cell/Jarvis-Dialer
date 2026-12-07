# Changelog

All notable changes to **JARVIS Phone** (`com.rupam.jarvis.phone`) are documented in this file.

## [1.0.0] — Production Release

### Highlights
- **Handcrafted Vector Adaptive Icon**: Replaced all raster prototype artwork with a precision geometric Android Adaptive Vector Icon (`ic_launcher_foreground`, `ic_launcher_background`, Android 13+ `ic_launcher_monochrome`) and matching vector-rendered density PNGs.
- **Material 3 Google Phone Surfaces + 3D Warm Cotton Tactile Buttons**: Unified flat Material 3 tonal lists, headers, and bottom navigation with matte 3D Warm Cotton tactile finish pills, circular action controls, Dialpad FAB, and numeric keys across **Warm Cotton Light**, **Warm Obsidian Dark**, and **Follow System** themes.
- **Zero-Placeholder Production Architecture**: Removed all seeded contacts, fake call logs, synthetic audio files, hardcoded carrier/OEM strings, and loopback call simulators in favor of live Android `SubscriptionManager` / `TelecomManager` profiling and one-tap device contact & call log sync.
- **Strict Default Phone App Gating & Real Telecom Engine**: Enforced `ROLE_DIALER` before outgoing calls (while preserving emergency `ACTION_DIAL` access), added `NotificationCompat.CallStyle` active call notifications, eliminated audio-route feedback loops and timer resets, and wired real multi-call Hold, Swap, and Conference Merge.
- **Hardware M4A & 16-bit PCM WAV Recorder**: Implemented genuine `MediaRecorder` AAC/M4A and `AudioRecord` 16-bit PCM WAV recording with real acoustic waveform extraction in the Recordings Vault.
- **Automated GitHub Releases**: Added GitHub Actions CI/CD workflow that compiles, tests, and publishes a single ready-to-install `JARVIS-Phone-latest.apk` to the rolling `latest` GitHub Release on every push.
