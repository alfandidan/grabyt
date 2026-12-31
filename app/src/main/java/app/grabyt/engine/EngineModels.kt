package app.grabyt.engine

/** Stable identifier for one download, a UUID string. */
typealias TaskId = String

enum class FormatKind { VIDEO, AUDIO }

enum class DownloadStatus {
    QUEUED, RESOLVING, DOWNLOADING, MERGING, SAVING, PAUSED, COMPLETED, FAILED, CANCELLED;

    val isTerminal: Boolean get() = this == COMPLETED || this == FAILED || this == CANCELLED
    val isActive: Boolean get() = this == RESOLVING || this == DOWNLOADING || this == MERGING || this == SAVING
}

data class FormatChoice(
    val formatId: String,
    val kind: FormatKind,
    /** Fixed container: mp4, m4a or mp3. Never taken from extractor output. */
    val container: String,
    val resolution: String? = null,
    val height: Int? = null,
    val bitrateKbps: Long? = null,
    val approxSizeBytes: Long? = null,
)

data class MediaMetadata(
    val videoId: String,
    val title: String,
    val durationSeconds: Long,
    val thumbnailUrl: String?,
    val availableFormats: List<FormatChoice> = emptyList(),
    val isAgeGated: Boolean = false,
    val isPrivate: Boolean = false,
    val isUnavailable: Boolean = false,
)

data class DownloadProgress(
    val taskId: TaskId,
    val status: DownloadStatus,
    val bytesTransferred: Long = 0,
    val bytesTotal: Long? = null,
    val speedKbps: Double? = null,
    val etaSeconds: Long? = null,
    /** RESOLVING, DOWNLOADING, MERGING or SAVING. */
    val stage: String,
)

data class EngineError(
    val code: String,
    val message: String,
    val recoverable: Boolean,
    val userFacingCopy: String,
)

data class UpdateResult(
    val channel: String,
    val previousVersion: String?,
    val newVersion: String?,
    val success: Boolean,
)

enum class DestinationKind { MEDIA_STORE, SAF_TREE }

data class Destination(
    val kind: DestinationKind,
    /** SAF tree URI when kind == SAF_TREE. */
    val treeUri: String? = null,
    /** Movies/GrabYT or Music/GrabYT when kind == MEDIA_STORE. */
    val relativeFolder: String? = null,
)

data class DownloadRequest(
    val taskId: TaskId,
    /** Must be the canonical https://www.youtube.com/watch?v=<11-char id> URL. */
    val url: String,
    val videoId: String,
    val title: String,
    val formatChoice: FormatChoice,
    /** yt-dlp `-f` selector, produced by core FormatSelector from the chosen format. */
    val selector: String,
    /** yt-dlp `-S` sort order, or null. */
    val sort: String? = null,
    /** Audio-only output format ("m4a" or "mp3"), or null for video. */
    val audioFormat: String? = null,
    val destination: Destination,
    val autoDownload: Boolean = false,
    /** Directory where the engine writes the internal, fixed-name output file. */
    val stagingDirPath: String,
    val wifiOnly: Boolean = false,
)

/** Small result wrapper so the contract does not depend on kotlin.Result quirks. */
sealed class EngineResult<out T> {
    data class Success<T>(val value: T) : EngineResult<T>()
    data class Failure(val error: EngineError) : EngineResult<Nothing>()
}

interface DownloaderEngine {
    /** One-time unpack/init of bundled yt-dlp + ffmpeg binaries. Idempotent. */
    suspend fun initialize(): EngineResult<Unit>

    /** Resolve title, duration, thumbnail, and formats for a canonical URL. */
    suspend fun fetchMetadata(url: String): EngineResult<MediaMetadata>

    /** Run one download. onProgress may be called from a background thread. */
    suspend fun download(
        request: DownloadRequest,
        onProgress: (DownloadProgress) -> Unit,
    ): EngineResult<TaskId>

    /** Kill the running engine process for this task. Safe to call if not running. */
    suspend fun cancel(taskId: TaskId): EngineResult<Unit>

    /** Self-update yt-dlp from the fixed official channel ("stable" only). */
    suspend fun updateEngine(channel: String): EngineResult<UpdateResult>

    /** Current yt-dlp version string for settings/status, or null if unavailable. */
    suspend fun engineVersion(): String?

    /** Absolute path of the completed staging file for this request, or null if absent. */
    fun outputFile(request: DownloadRequest): String?
}
