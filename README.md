# GrabYT

Lightweight, personal-use Android app for downloading YouTube videos with minimal friction: tap **Share** on a video in YouTube, pick GrabYT, and save it straight to your phone.

No accounts, no login, no cookies, no ads, and no analytics. Designed for personal sideloading (not for Google Play).

## Features

- **Share-to-download overlay:** Sharing a YouTube link (`youtube.com/watch`, `youtu.be`, `shorts`, `m.youtube.com`, `music.youtube.com`) opens a compact Material 3 dark bottom sheet directly over your current app.
- **Format & quality picker:** Choose **Video (MP4: 1080p / 720p / 480p / 360p)** or **Audio only (M4A / MP3)**, with a **Remember & auto-download next time** toggle.
- **Background download queue:** Runs in a Room-backed `dataSync` foreground service with persistent notification progress, Pause/Resume/Cancel/Retry, and Android 15+ `onTimeout` handling.
- **Public media storage:** Writes through `MediaStore` (`IS_PENDING` 1 → 0) into `Movies/GrabYT` or `Music/GrabYT`, or into a user-chosen SAF folder, so Gallery and music apps detect downloads immediately.
- **Three clean tabs:**
  - **Downloads:** Active queue, progress/speed/ETA, completed Open/Share actions, `+` paste-link dialog, and clipboard detection banner.
  - **History:** Searchable download log with Re-download and Delete (with optional local file removal).
  - **Settings:** Default format/quality, auto-download on share, Wi-Fi-only switch, save folder picker, and one-tap **Update downloader engine** button.

## Architecture

```text
app.grabyt
├── core     # Domain helpers: URL validator, filename sanitizer, intent parser, state machine, format selector, error mapper
├── data     # Room database (download_items) and Preferences DataStore settings
├── engine   # Only package allowed to import youtubedl-android / ffmpeg (DownloaderEngine interface)
├── service  # dataSync foreground service, queue runner, notifications, onTimeout recovery
├── storage  # Staging under cacheDir, MediaStore IS_PENDING / SAF export, read-only content:// intents
└── ui       # Material 3 dark Compose theme, ShareActivity overlay, Downloads / History / Settings screens
```

### Security & privacy highlights

- Strict `https://` YouTube hostname allowlist and 11-character video ID canonicalization (`https://www.youtube.com/watch?v=<id>`).
- Explicit `--` option terminator before the canonical URL passed to `yt-dlp`; no shell invocation.
- Filename sanitization, `cacheDir`-confined staging, and automatic cleanup on cancel or failure.
- `allowBackup="false"`, `usesCleartextTraffic="false"`, system CAs only, minimal permissions (`INTERNET`, `ACCESS_NETWORK_STATE`, `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`).
- `ShareActivity` exported only for `ACTION_SEND` + `text/plain`; `DownloadService` is non-exported.
- Signed stream URLs are never persisted in Room, DataStore, logs, or filenames.

## Tech stack

- Kotlin `2.5.0` (AGP `9.5.3` built-in Kotlin), Gradle `9.6.0`, JDK 17+ (built with JDK 25)
- Jetpack Compose (Material 3, BOM `2026.12.00`), Coil `2.7.0`
- Room `2.8.5` (KSP `2.3.16`), DataStore Preferences `1.3.0`
- [`youtubedl-android`](https://github.com/yausername/youtubedl-android) `0.18.1` (`library` + `ffmpeg`, bundling Python `3.12.11`, FFmpeg `7.1.1`, QuickJS `2025-04-26`, and `yt-dlp`)
- `minSdk = 29` (Android 10+), `compileSdk = 37`, `targetSdk = 37`

## Build & install

Prerequisites: Android SDK (API 37 / build-tools 36.0.0) and JDK 17+.

```bash
# Run unit tests (52 tests across 7 suites)
./gradlew testDebugUnitTest

# Build debug APKs (arm64-v8a and x86_64 splits)
./gradlew assembleDebug

# Build release APKs (unsigned unless you configure signingConfigs in app/build.gradle.kts)
./gradlew assembleRelease

# Install arm64 debug APK onto a connected phone
adb install -r app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
```

## Signing a release APK

Android requires APKs to be signed before installation. `assembleRelease` outputs unsigned split APKs under `app/build/outputs/apk/release/`. To install a release build on your device, sign it with your own keystore using `apksigner` (or configure `signingConfigs` locally without committing keystore credentials).

## Verified on hardware

Tested on **Infinix X6831** (Android 13, `arm64-v8a`, 4 KB pages):
- Cold launch, translucent share-sheet overlay, and all 3 main tabs.
- Live YouTube metadata fetch and download to `Movies/GrabYT/Me at the zoo.mp4` (`h264` + `aac`, `is_pending=0`, staging cleaned).
- Gallery playback via **Open** (`ACTION_VIEW` `content://` URI).
- Bundled FFmpeg `libmp3lame` encode inside the app sandbox (`libc++_shared.so` is provided by the unpacked Python payload).

## Known notes

- Play Store does not allow YouTube downloader apps; distribute/install for personal use only.
- Upstream `youtubedl-android:0.18.1` has open issues for 16 KB page-size devices (`libwebp` in `libffmpeg.zip.so`, issue #365), QuickJS per-request startup overhead (issue #371), and no signature/hash verification in `updateYoutubeDL()`.
- Reading the clipboard on app resume triggers Android 12+'s paste notification toast.
- APKs are large (~120 MB per ABI) because they bundle Python, FFmpeg, QuickJS, and `yt-dlp`.

## Documentation

- [Design doc](docs/superpowers/specs/2026-12-31-grabyt-design.md)
- [Architecture spec](docs/SPEC.md)
- [Research notes](docs/RESEARCH.md)
- [Security checklist](docs/SECURITY.md)
