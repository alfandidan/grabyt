# GrabYT — Design Doc

Date: 2026-12-31
Status: Approved (2026-12-31)
Owner: Alfandidan
Package (working): `app.grabyt`
Platform: Android (personal sideloaded APK, not for Google Play)

## 1. Intent & Why
Build a lightweight, personal-use Android app that lets the user download YouTube videos with minimal friction: tap **Share** on a video in the YouTube app, pick GrabYT, and download it straight to the phone. No accounts, no login, no ads, no analytics.

## 2. Goals, Non-Goals, Anti-Goals
### Goals (v1)
1. **Share-to-download overlay:** Sharing a YouTube URL (`youtube.com/watch`, `youtu.be`, `youtube.com/shorts`, `m.youtube.com`, `music.youtube.com`) opens a compact modal bottom sheet directly over YouTube without forcing a full-app jump.
2. **Metadata & format choice:** The sheet displays thumbnail, title, duration, and approximate size (when available), offering:
   - Video (MP4): 1080p, 720p, 480p, 360p (falls back cleanly to best available <= chosen cap).
   - Audio only: M4A or MP3.
   - Toggle: **Remember & auto-download next time** (skips extra tap on future shares).
3. **Background download queue:** Downloads run in an Android foreground service with persistent notification progress, pause/cancel, and retry. Survives switching back to YouTube or locking the screen.
4. **Public media storage:** Completed files are saved via `MediaStore` into public `Movies/GrabYT` (video) or `Music/GrabYT` (audio), or a user-chosen folder via SAF, so Gallery and music apps see them immediately.
5. **Main app (3 tabs):**
   - **Downloads:** active queue (progress, speed/ETA, pause/resume/cancel/retry) and completed items (one-tap Open or Share).
   - **History:** searchable log of downloaded items with re-download and delete (optionally delete local file).
   - **Settings:** default format/quality, auto-download on share toggle, Wi-Fi-only switch, save folder picker, and one-tap **Update downloader engine** action.
6. **Paste-link fallback:** `+` button on Downloads plus optional clipboard detection banner when the app opens with a YouTube URL copied.
7. **Dark-mode native UI:** Clean Material 3 dark theme, responsive across phone widths and large font scales.

### Non-Goals (v1)
- iOS version.
- Google Play Store compliance / public distribution.
- Accounts, YouTube login/cookies, subscriptions, or cloud sync.
- Built-in video/audio player (uses Android `ACTION_VIEW` intents to open in existing apps).
- Ads, analytics, telemetry, crash-reporting SDKs.
- Playlist/channel bulk downloads (can be considered in v2).

### Anti-Goals
- Never block or freeze the UI while resolving video metadata.
- Never silently drop a failed download without a clear error and Retry action.
- Never couple UI or queue logic directly to `yt-dlp` classes (must sit behind an isolated `DownloaderEngine` interface).
- Never persist temporary signed stream URLs in Room/disk (only original YouTube URL, metadata, status, and output URI/path).

## 3. Constraints & Local Environment
- Host: Fedora Linux with Android SDK (`platforms/android-37.0`, `android-37.1`, `build-tools/36.0.0`), Gradle `9.6.0` cached, JDK 25, `adb` ready.
- Cached Gradle artifacts already available locally: AGP `9.5.3`, Kotlin `2.5.0`, Compose BOM `2026.12.00`, Room `2.8.5`.
- Because YouTube changes break extractors periodically, the extraction engine must be isolated and self-updatable at runtime.
- Android 14–16+ foreground service rules (`dataSync` / permissions / timeouts) and 16KB native library page-size requirements must be checked before scaffolding.

## 4. Approaches Considered
1. **Native Kotlin + Jetpack Compose + on-device `yt-dlp` (Recommended & Approved)**
   - Best format selection, video+audio merging (via bundled `ffmpeg`), Shorts support, and fast runtime `yt-dlp` updates.
   - Trade-off: larger APK (~40–60 MB per ABI).
   - Fits existing local Android SDK/Gradle cache immediately.
2. **Native Kotlin + Compose + pure JVM extractor (e.g., NewPipeExtractor)**
   - Tiny APK (<10 MB), no bundled Python/ffmpeg.
   - Trade-off: harder to merge high-res adaptive streams (1080p MP4), slower updates when YouTube changes, more brittle audio conversion (MP3).
3. **Cross-platform (Flutter / React Native)**
   - Rejected: no Flutter/Dart/Expo toolchain installed on this machine, and Android Share-Sheet transparent overlay + foreground services are cleaner in native Kotlin.

## 5. Team Split (Workflow Rule)
All phases are split across OpenBot team agents by role:
- **Research Engineer:** Verify exact latest stable `youtubedl-android` (or equivalent), AGP 9.5 / Gradle 9.6 / Kotlin 2.5 / Android 37 / 16KB page-size compatibility, foreground service limits, and `yt-dlp` update API.
- **Solutions Architect:** Produce `docs/SPEC.md` (architecture, module boundaries, contracts, Room schema, state machine, error taxonomy, acceptance criteria).
- **Security Reviewer:** Produce `docs/SECURITY.md` (threat checklist, URL/intent validation, filename sanitization, update integrity, permissions) and later review final code.
- **Backend Engineer:** Implement Gradle setup, `DownloaderEngine` (yt-dlp wrapper), Room DB, Download Queue + Foreground Service, MediaStore/SAF storage, unit tests.
- **Frontend Engineer:** Implement Material 3 dark theme, Share-Sheet Activity overlay, Downloads/History/Settings screens, clipboard banner, UI wiring.
- **Code Reviewer:** Review diffs for bugs, lifecycle leaks, Compose issues, and spec drift.
- **QA Engineer:** Verify build, unit tests, emulator/offscreen checks, and acceptance criteria matrix.

## 6. Left to Builder / Architect
- Exact package structure (`core`, `data`, `engine`, `service`, `ui`).
- Exact dependency versions verified from official docs and local Gradle cache.
- Exact visual spacing, icons, and copy (Indonesian or English: default English to match user prompt, concise plain labels).
- Whether to use WorkManager + Foreground Service or a pure Foreground Service with Room persistence for the queue (Architect to recommend with trade-offs).
