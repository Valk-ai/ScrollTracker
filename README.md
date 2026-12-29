# ScrollTracker

Native Android digital wellbeing app (Kotlin + Jetpack Compose, Material You) that tracks and strictly enforces limits on **Instagram Main Feed** and **Instagram Reels** (supporting `com.instagram.android` and `com.instagram.lite`) — while strictly ignoring **DMs, Profiles, Stories, Camera/Posting, and Search/Explore**.

## Key Features

- **Main Feed Hybrid Counting**: Tracks distinct posts passed via transient in-memory node fingerprint hashes, falling back to downward scroll-distance units (`~0.85 × viewport height = 1 post`) if Instagram updates its layout IDs. Ignores upward scrolls and horizontal carousel swipes.
- **Reels Counting**: Detects discrete reel transitions with a 500 ms dwell debounce and suppresses bounce-backs to the previous reel.
- **Brain Health Score (0–100%)**: Limit-normalized daily score weighted 60% Reels / 40% Main Feed when both caps are active (or 100% driven by the sole active cap). Always-blocking Reels (`0`) with 0 watched does not penalize your score.
- **Smart Feed Lock (Strict Mode)**: Open Instagram freely to reach DMs or Profile even when locked. Start scrolling the Main Feed past the grace threshold and a full-screen blocker intercepts scrolling with **Leave Instagram** and **Go to DMs** (no snooze).
- **Strict Friction**: Tightening caps or adding schedules applies instantly. Raising caps, lowering cooldowns, pausing tracking, or disabling/deleting active schedules requires a **30-second countdown hold-screen**.
- **Floating Pill Overlay**: Draggable, edge-snapping counter pill rendered via `TYPE_ACCESSIBILITY_OVERLAY` (no separate "Display over other apps" permission required). Appears strictly on Main Feed and Reels.
- **Local-First Privacy**: Zero `INTERNET` permission, `allowBackup="false"`, no accounts in v1. Only timestamps, surface enums, counting methods, durations, and random UUID session IDs are stored on-device in Room (WAL mode) with sync-ready fields for optional future cloud sync.
- **Insights & Diagnostics**: 7-day / 30-day stacked Compose Canvas charts, peak scrolling hours, under-limit streaks, Scroll Simulator, Live Accessibility Node Inspector (structural IDs only), and custom Instagram view-ID overrides.

## Sideloading on Android (Including Android 13+)

1. Build or download `app-debug.apk` from GitHub Actions (`ScrollTracker-debug-apk` artifact) and install it on Android 8.0+ (API 26+).
2. Open **ScrollTracker** and follow the onboarding wizard.
3. On **Android 13+**, sideloaded apps show **"Restricted setting"** when toggling Accessibility Service:
   - Open **Settings → Apps → ScrollTracker** (or tap **Open App Info** in onboarding)
   - Tap the **⋮** menu in the top-right corner → **Allow restricted settings**
   - Return to **Accessibility → ScrollTracker Feed Monitor** and enable it.
4. *(Recommended on Samsung, Xiaomi, Oppo, Vivo)* Set ScrollTracker's battery usage to **Unrestricted** so the OS does not kill the background monitor.

## Local Build & Tests

Requires JDK 17+ and Android SDK (`platform 35`, `build-tools 35.0.0`). Set `sdk.dir` in `local.properties`:

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

Output APK: `app/build/outputs/apk/debug/app-debug.apk`.

## If Instagram Changes Its UI

1. Open **Settings → Diagnostics & Calibrator** in ScrollTracker.
2. Open Instagram on Main Feed or Reels, switch back, and inspect the **Live Accessibility Node Inspector** (resource IDs and class names only — no text or captions are ever shown or logged).
3. Paste updated entry names (without the `com.instagram.android:id/` prefix) into **Custom Instagram view-ID overrides** and tap **Save IDs**.
