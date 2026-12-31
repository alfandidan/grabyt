# GrabYT — Architecture & Testable Specification

**Package:** `app.grabyt`  
**Platform:** Android (personal sideloaded APK, not for Google Play)  
**Approved stack:** Native Kotlin + Jetpack Compose (Material 3 dark) + Room + on-device yt-dlp wrapped behind an isolated `DownloaderEngine` interface  
**Source of truth:** `docs/superpowers/specs/2026-12-31-grabyt-design.md` (approved 2026-12-31)  
**Owner:** Solutions Architect  
**Status:** Draft specification — for implementation by Backend Engineer and Frontend Engineer. No implementation code, no builds, no commits in this document.

---

## 1. System Boundary & Package Layout

Six packages with one strict rule: **nothing outside `app.grabyt.engine` may import `youtubedl-android`** (or any ffmpeg binding). The engine is the only YouTube-facing layer.

### Dependency direction (Mermaid)

```mermaid
graph TD
    UI[app.grabyt.ui] --> Core[app.grabyt.core]
    UI --> Data[app.grabyt.data]
    Core --> Engine[app.grabyt.engine]
    Core --> Data
    Service[app.grabyt.service] --> Data
    Service --> Engine
    Service --> Storage[app.grabyt.storage]
    Storage --> MediaStore[(MediaStore / SAF)]
    Engine --> ytdl[youtubedl-android + ffmpeg]
    Data --> Room[(Room DB)]
    Data --> DS[(DataStore)]

    style ytdl fill:#f96,stroke:#333
```

### Package responsibility table

| Package | May depend on | May NOT depend on | Responsibility |
|---|---|---|---|
| `app.grabyt.ui` | `core`, `data` | `engine`, `service`, `storage`, `youtubedl-android` | Compose screens, ShareActivity overlay, bottom sheet, notification UI |
| `app.grabyt.core` | `engine` (interface only), `data` | `ui`, `service`, `storage` | Use cases, domain models, URL normalization, state machine rules |
| `app.grabyt.data` | — | `ui`, `engine`, `service`, `storage` | Room entities/DAOs, DataStore settings, repository |
| `app.grabyt.engine` | `youtubedl-android` | `ui` | **Only package allowed to import yt-dlp / ffmpeg.** `DownloaderEngine` contract |
| `app.grabyt.service` | `data`, `engine`, `storage` | `ui` | Foreground service, download queue, notification channel |
| `app.grabyt.storage` | — | `ui`, `engine`, `service` | MediaStore + SAF write paths, staging, cleanup, content-URI sharing |

`app.grabyt.ui` and `app.grabyt.service` must never reference `youtubedl-android` classes. They talk to the engine only through `DownloaderEngine`.

---

## 2. DownloaderEngine Contract (Specification Sketch)

Kotlin interface sketch below is **specification only**, not production code. Exact method names, return types, and `youtubedl-android` versions are **VERIFY** items against official docs and the local Gradle cache.

```kotlin
// SPECIFICATION SKETCH — not production code. Signatures VERIFY against youtubedl-android.
package app.grabyt.engine

interface DownloaderEngine {

    /** One-time setup: unpack/check bundled yt-dlp + ffmpeg binaries. VERIFY init API. */
    suspend fun initialize(): Result<Unit, EngineError>

    /** Resolve title, duration, thumbnail, and format list for a YouTube URL. */
    suspend fun fetchMetadata(url: String): Result<MediaMetadata, EngineError>

    /** Start a download. Returns a stable taskId. onProgress streams DownloadProgress. */
    suspend fun download(
        request: DownloadRequest,
        onProgress: (DownloadProgress) -> Unit
    ): Result<TaskId, EngineError>

    /** Cancel an in-flight or queued task. Removes staging/partial files via storage layer. */
    suspend fun cancel(taskId: TaskId): Result<Unit, EngineError>

    /** Self-update the extraction engine from the named channel (e.g. "stable"). */
    suspend fun updateEngine(channel: String): Result<UpdateResult, EngineError>
}
```

### Data models

**TaskId** — `String` (UUID), stable for the life of one download.

**MediaMetadata**
- `videoId: String`
- `title: String`
- `durationSeconds: Long`
- `thumbnailUrl: String?`
- `availableFormats: List<FormatChoice>`
- `isAgeGated: Boolean`
- `isPrivate: Boolean`
- `isUnavailable: Boolean`

**FormatChoice**
- `formatId: String`
- `kind: FormatKind` — `VIDEO` or `AUDIO`
- `container: String` — `mp4`, `m4a`, or `mp3`
- `resolution: String?` — e.g. `1080p`, `720p`, `480p`, `360p` (video only)
- `height: Int?`
- `bitrateKbps: Long?`
- `approxSizeBytes: Long?`

**DownloadProgress**
- `taskId: TaskId`
- `status: DownloadStatus` (see state machine in §4)
- `bytesTransferred: Long`
- `bytesTotal: Long?`
- `speedKbps: Double?`
- `etaSeconds: Long?`
- `stage: String` — `RESOLVING`, `DOWNLOADING`, `MERGING`, `SAVING`

**EngineError**
- `code: String` (see §7 error taxonomy)
- `message: String`
- `recoverable: Boolean`
- `userFacingCopy: String`

**UpdateResult**
- `channel: String`
- `previousVersion: String?` — **VERIFY** version field availability from yt-dlp update API
- `newVersion: String?`
- `success: Boolean`

**DownloadRequest**
- `url: String` (normalized YouTube URL)
- `formatChoice: FormatChoice`
- `destination: Destination` — `Movies/GrabYT`, `Music/GrabYT`, or SAF tree URI
- `autoDownload: Boolean`

---

## 3. Share-Sheet Activity & Intent Contract

### ShareActivity

- Exported activity with `android:theme` transparent/translucent (dialog-like overlay over YouTube).
- Intent filter: `ACTION_SEND`, `text/plain`, category `DEFAULT`.
- Label: `GrabYT` (concise plain label).

### URL extraction & normalization

Input sources (in order): `Intent.EXTRA_TEXT`, `Intent.EXTRA_STREAM` (if a URL string), clipboard fallback.

Normalization rules (implemented in `app.grabyt.core`, never in the Activity):
1. Accept `youtube.com/watch?v=...`, `youtu.be/...`, `youtube.com/shorts/...`, `m.youtube.com/...`, `music.youtube.com/...`.
2. Reject non-YouTube hosts → `EngineError.INVALID_URL`.
3. Strip tracking parameters safely: `utm_*`, `si`, `feature`, `fbclid`, `igshid`, and similar known tracking keys. Keep `v`, `list` is ignored (playlists out of scope — single video only), `t`/`start` may be kept or dropped (VERIFY behavior).
4. Canonicalize to `https://www.youtube.com/watch?v=<id>` for internal use; keep original for display.
5. **VERIFY** exact tracking-param allowlist with Security Reviewer before implementation.

### Auto-download vs. sheet

| Condition | Behavior |
|---|---|
| `auto_download_on_share == true` | Skip the sheet. Enqueue directly with saved defaults (format, quality, destination). Show persistent notification. |
| `auto_download_on_share == false` | Show compact modal bottom sheet over YouTube with thumbnail, title, duration, format choice, and "Remember & auto-download next time" toggle. |

### Handoff to queue without leaking Activity context

- Activity exposes only a `ShareResult` (normalized URL + chosen format + destination) to a ViewModel/repository.
- `DownloaderEngine`, queue, and service receive no `Activity`, `Context` beyond `ApplicationContext`, and no UI callbacks. Progress flows via `Flow<DownloadProgress>` from the service/repository to UI.
- **Rule:** no Activity/Fragment references stored in engine, service, or repository singletons.

---

## 4. Queue & Background Execution

### Comparison: Foreground Service (dataSync) + Room vs. WorkManager + ForegroundInfo

| Concern | Foreground Service (type `dataSync`) + Room queue | WorkManager + ForegroundInfo | Winner |
|---|---|---|---|
| Cancellation control | Explicit `cancel(taskId)` stops the download immediately | Constrained; worker stop is cooperative | Foreground Service |
| Pause / resume | Direct engine-level pause and resume | Complex; requires re-scheduling | Foreground Service |
| Persistent notification | Native, full control of progress, pause/cancel/retry actions | Possible via ForegroundInfo but more indirection | Foreground Service |
| Android 15+ 6-hour timeout | Must restart service or use allowed foreground service type; **VERIFY** exact timeout handling | 6-hour limit per work request; rescheduling needed | Tie (both need care) |
| Process death recovery | `START_REDELIVER_INTENT` / restart `onStartCommand`, queue rebuilt from Room | Automatic rescheduling from persisted work | Tie |
| Wi-Fi-only constraint | Connectivity check before each start (simple) | Network constraints built-in | WorkManager |
| Implementation complexity | Moderate | Higher for fine-grained pause/cancel | Foreground Service |

### Recommendation

**Dedicated Foreground Service (type `dataSync` on Android 15+) backed by a Room-persisted queue.** Reasons: the product requires a persistent notification with pause/cancel/retry, immediate cancellation, and pause/resume — all direct in a service. WorkManager adds indirection without a clear benefit for a personal sideloaded app. Wi-Fi-only is enforced as a pre-check in the queue processor.

Android 15+ 6-hour foreground service timeout and 16KB native page-size requirements are **VERIFY** items before scaffolding (Research Engineer).

### Download state machine

```mermaid
stateDiagram-v2
    [*] --> QUEUED
    QUEUED --> RESOLVING : engine.fetchMetadata
    RESOLVING --> DOWNLOADING : metadata resolved
    DOWNLOADING --> MERGING : adaptive streams need ffmpeg merge
    MERGING --> SAVING : merge complete
    SAVING --> COMPLETED : file finalized to MediaStore/SAF
    DOWNLOADING --> PAUSED : user pause
    PAUSED --> DOWNLOADING : user resume
    PAUSED --> CANCELLED : user cancel
    DOWNLOADING --> CANCELLED : user cancel
    DOWNLOADING --> FAILED : error
    MERGING --> FAILED : ffmpeg error
    SAVING --> FAILED : storage error
    FAILED --> QUEUED : user retry
    QUEUED --> CANCELLED : user cancel
    COMPLETED --> [*]
    FAILED --> [*]
    CANCELLED --> [*]
```

States:
- `QUEUED` — accepted, waiting for processor
- `RESOLVING` — `fetchMetadata` in progress
- `DOWNLOADING` — stream transfer active
- `MERGING` — video+audio merge via ffmpeg (VERIFY ffmpeg merge step availability)
- `SAVING` — atomic copy/finalize to public media store
- `PAUSED` — user-paused, resumable
- `COMPLETED` — file available via content URI
- `FAILED` — terminal unless user retries
- `CANCELLED` — terminal, staging cleaned

---

## 5. Room Schema & Settings DataStore

### Single unified table: `download_items`

Recommendation: one table with an `item_type` flag (`DOWNLOAD` / `HISTORY`) instead of two tables — simpler migrations, one query for both screens, and re-download is just re-queueing a `HISTORY` row.

| Column | Type | Nullable | Notes |
|---|---|---|---|
| `id` | INTEGER | PK, AUTOINCREMENT | |
| `item_type` | TEXT | NOT NULL | `download` or `history` |
| `original_url` | TEXT | NOT NULL | YouTube URL as shared |
| `normalized_url` | TEXT | NOT NULL | Canonical `www.youtube.com/watch?v=...` |
| `video_id` | TEXT | | Extracted video id |
| `title` | TEXT | | From metadata |
| `duration_seconds` | INTEGER | | |
| `format_kind` | TEXT | NOT NULL | `video` or `audio` |
| `resolution` | TEXT | | `1080p`/`720p`/`480p`/`360p` or null |
| `container` | TEXT | | `mp4`/`m4a`/`mp3` |
| `status` | TEXT | NOT NULL | See §4 state machine |
| `bytes_transferred` | INTEGER | DEFAULT 0 | |
| `bytes_total` | INTEGER | | |
| `output_uri` | TEXT | | Returned MediaStore/SAF content URI |
| `output_relative_path` | TEXT | | `Movies/GrabYT/file.mp4` etc. |
| `size_bytes` | INTEGER | | Final file size |
| `error_code` | TEXT | | See §7 |
| `error_message` | TEXT | | |
| `retry_count` | INTEGER | DEFAULT 0 | |
| `auto_download` | INTEGER | DEFAULT 0 | 0/1 |
| `wifi_only` | INTEGER | DEFAULT 0 | 0/1 |
| `source` | TEXT | NOT NULL | `share`, `paste`, or `clipboard` |
| `created_at` | INTEGER | NOT NULL | Epoch ms |
| `updated_at` | INTEGER | NOT NULL | Epoch ms |
| `completed_at` | INTEGER | | Epoch ms |

### Indices
- `idx_download_items_status` on `status`
- `idx_download_items_created` on `created_at DESC`
- `idx_download_items_url` on `normalized_url` (supports dedup/re-download lookup)

### Explicit storage rule
Never persist signed stream URLs, tokens, or cookies. Only the original YouTube URL, metadata, status, and output URI/path may be written to Room or disk.

### DataStore settings contract (Proto DataStore, VERIFY library version)

| Key | Type | Default | Description |
|---|---|---|---|
| `default_format` | String | `video` | `video` or `audio` |
| `default_quality` | String | `720p` | Resolution cap |
| `auto_download_on_share` | Boolean | `false` | Skip sheet on share |
| `wifi_only` | Boolean | `false` | Refuse mobile data |
| `save_location` | String | `Movies/GrabYT` | or `Music/GrabYT` |
| `saftree_uri` | String | | User-chosen SAF folder URI |
| `engine_channel` | String | `stable` | Update channel |
| `engine_version` | String | | VERIFY — populated after successful update |

---

## 6. Storage Contract (MediaStore + SAF)

### Staging
- All downloads begin in app-private cache: `context.cacheDir/GrabYT-staging/<taskId>.part`.
- No partial output is ever written directly into `Movies/GrabYT` or `Music/GrabYT`.

### Finalize
1. Reserve a MediaStore row with `IS_PENDING = 1` (or SAF `DocumentFile.createFile` in the user-chosen tree).
2. Atomically move/copy the staged file into place.
3. Clear `IS_PENDING` (`0`) so Gallery and music apps see the file immediately.
4. Return the content URI (`content://media/...` or SAF URI) to the queue/repository.

Video → `MediaStore.Video`, audio → `MediaStore.Audio`, folder `Movies/GrabYT` / `Music/GrabYT`. SAF folder picker is the override destination. MediaStore behavior on target APIs (Android 37, 16KB pages) is **VERIFY**.

### Cleanup
- On cancel or failure: delete the staging `.part` and any partial output file; remove the pending MediaStore row if created.
- Temp files older than 7 days may be swept on app start (non-critical housekeeping).

### Duplicate filename policy
If `title.ext` already exists in the destination folder, use `title (1).ext`, `title (2).ext`, … (counter before extension). Timestamp suffix is an alternative — one policy must be chosen and applied consistently (VERIFY with UI copy).

### Sharing completed files
- Returned content URI is shared via `ACTION_VIEW` (open in player) or `ACTION_SEND` (send to another app), with `FLAG_GRANT_READ_URI_PERMISSION` and temporary URI permission grants. No file paths are exposed outside the app.

---

## 7. Error Taxonomy & User-Facing Copy

Copy is concise plain English labels (design doc default: English).

| Code | Trigger | User-facing copy | Recoverable | Suggested action |
|---|---|---|---|---|
| `INVALID_URL` | Not a YouTube link or malformed | "Invalid YouTube link." | No | Paste a valid YouTube link |
| `OFFLINE_NO_WIFI` | No network, or Wi-Fi-only on mobile | "No internet connection." | Yes | Retry when online |
| `VIDEO_UNAVAILABLE_PRIVATE_AGE_GATED` | Removed, private, or age-gated video | "Video unavailable (private, removed, or age-restricted)." | No | Choose another video |
| `DISK_FULL` | Storage full | "Storage full. Free space or pick another folder." | No | Free space / change folder |
| `FFMPEG_MERGE_ERROR` | Video+audio merge failed | "Failed to merge video and audio." | Yes | Retry; update engine |
| `TIMEOUT` | Download exceeded limit | "Download timed out. Try again." | Yes | Retry |
| `ENGINE_OUTDATED` | yt-dlp extractor broken by YouTube change | "Download engine outdated. Update engine." | Yes | One-tap Update engine |
| `UPDATE_FAILED` | Engine update download/install failed | "Failed to update download engine." | Yes | Retry / check connection |
| `STORAGE_PERMISSION_DENIED` | MediaStore/SAF write denied | "Storage permission denied." | No | Grant permission / pick folder |
| `CANCELLED_BY_USER` | User cancelled | "Cancelled." | No | — |

Every failure surfaces the copy above plus a Retry action where recoverable. Failed downloads are never silently dropped.

---

## 8. Wave-Ordered Implementation Plan & Acceptance Criteria

Work splits cleanly between Backend Engineer and Frontend Engineer so waves run in parallel without merge conflicts (backend owns `engine`, `data`, `service`, `storage`; frontend owns `ui`; `core` is shared but URL normalization/state machine are backend-led with frontend consuming interfaces).

### Wave 1 — Backend Engineer (foundation, no UI)

1. Gradle setup: version catalog (`libs.versions.toml`) — AGP 9.5.3, Gradle 9.6.0, JDK 25, Kotlin 2.5.0, Compose BOM 2026.12.00, Room 2.8.5 — **VERIFY** each against local cache/official docs; `youtubedl-android` version + API signatures **VERIFY** with Research Engineer.
2. `DownloaderEngine` interface + yt-dlp/ffmpeg wrapper skeleton behind the interface (engine package only).
3. Room DB: `download_items` unified table, DAOs, indices, migration plan.
4. Proto DataStore settings module with all §5 keys.
5. `DownloadQueue` repository + Foreground Service (`dataSync` on Android 15+) + Room-backed queue, process-death restart (`START_REDELIVER_INTENT`).
6. Storage module: MediaStore `IS_PENDING` flow, SAF `DocumentFile` fallback, staging cleanup, duplicate filename counter.
7. Unit tests: URL normalization, state transitions, filename dedup, error-code mapping.

**Wave 1 acceptance criteria:**
- Queue and item rows survive process kill; rebuild from Room on service restart.
- No `download_items` row ever contains a signed stream URL.
- Foreground service shows persistent notification with progress.
- `cancel(taskId)` deletes staging `.part` and any partial output.
- URL normalizer handles `watch`, `youtu.be`, `shorts`, `m.youtube.com`, `music.youtube.com` and strips tracking params.

### Wave 2 — Frontend Engineer (UI)

1. Material 3 dark theme (color, typography, shape), responsive on phone widths and large font scales.
2. `ShareActivity`: transparent/translucent theme, `ACTION_SEND` `text/plain` filter, URL extraction + delegation to core normalizer.
3. Compact modal bottom sheet over YouTube: thumbnail, title, duration, format choice (1080p/720p/480p/360p video; M4A/MP3 audio), "Remember & auto-download next time" toggle.
4. Downloads tab: active queue with progress, speed, ETA; pause/resume/cancel/retry; completed items with Open/Share.
5. History tab: searchable log, re-download, delete (optionally delete local file).
6. Settings tab: default format/quality, auto-download toggle, Wi-Fi-only switch, save-folder picker, one-tap "Update downloader engine".
7. `+` paste-link button + clipboard detection banner when app opens with a YouTube URL.
8. UI holds no Activity reference into engine/service (ViewModel + state flow only).

**Wave 2 acceptance criteria:**
- Share from YouTube opens the sheet directly over YouTube (no full-app jump).
- Auto-download enabled skips the sheet and enqueues with saved defaults.
- Tapping Open uses `ACTION_VIEW` with the returned content URI.
- Dark theme applied on all three tabs and the sheet.

### Wave 3 — Integration & QA (joint)

1. End-to-end: share → metadata → format pick → download → file visible in Gallery / music app.
2. Background run with screen locked: notification progress, pause/cancel/retry work.
3. One-tap engine update flow (`updateEngine` channel).
4. Acceptance criteria matrix signed off by QA Engineer; emulator/offscreen checks.

### Non-functional constraints (all waves)
- No accounts, login, ads, analytics, crash reporting, cloud sync.
- Built-in player is out of scope; uses `ACTION_VIEW` intents.
- Playlist/channel bulk downloads out of scope (v2 consideration).
- APK size ~40–60 MB per ABI (approved trade-off for bundled yt-dlp + ffmpeg).

---

## Unverified Items (VERIFY)

Marked throughout; consolidate before scaffolding:
1. Exact `youtubedl-android` version and API signatures (fetchMetadata, download, cancel, updateEngine).
2. AGP 9.5.3 / Gradle 9.6 / Kotlin 2.5 / Compose BOM 2026.12.00 compatibility in local cache.
3. Android 15+ foreground service 6-hour timeout handling for `dataSync` type.
4. 16KB native library page-size requirement for yt-dlp/ffmpeg binaries.
5. ffmpeg video+audio merge step availability and API.
6. MediaStore `IS_PENDING` behavior and column names on target APIs.
7. Tracking-parameter allowlist for URL normalization (with Security Reviewer).
8. Duplicate filename policy final choice (counter suffix vs timestamp).

---

**End of specification.** Implementation must not deviate from package boundaries, the `engine`-only `youtubedl-android` rule, the no-signed-URL storage rule, or the §4 state machine without a spec update.