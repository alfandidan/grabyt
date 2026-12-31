package app.grabyt.engine

/**
 * Pure description of the yt-dlp invocation. Built without any Android or
 * youtubedl-android types so unit tests can assert argument safety (SEC-URL-3, AC-02).
 */
data class CommandSpec(
    val options: List<Pair<String, String?>>,
    val extraBeforeUrl: List<String>,
    val url: String,
    val outputTemplate: String,
) {
    /** Flat argv view in the exact order handed to yt-dlp. */
    fun toArgv(): List<String> {
        val out = ArrayList<String>()
        for ((flag, value) in options) {
            out += flag
            if (value != null) out += value
        }
        out += extraBeforeUrl
        out += url
        return out
    }
}

object YtDlpArgumentBuilder {
    private val CANONICAL_URL = Regex("^https://www\\.youtube\\.com/watch\\?v=([A-Za-z0-9_-]{11})$")
    private val SAFE_SELECTOR = Regex("^[A-Za-z0-9_\\[\\]=<>^:.,+*/!-]+$")
    private val SAFE_SORT = Regex("^[A-Za-z0-9_:,]+$")
    private val SAFE_AUDIO_FORMAT = setOf("m4a", "mp3")

    /** Fixed, non-negotiable base flags. None of these values come from intents or titles. */
    val BASE_FLAGS: List<String> = listOf(
        "--ignore-config",
        "--no-playlist",
        "--no-mtime",
        "--no-cache-dir",
        "--newline",
        "--no-colors",
    )

    /**
     * Returns the argv spec for one task, or null when the URL is not already the
     * canonical https YouTube watch URL (defence in depth; the caller validates first).
     */
    fun buildDownload(request: DownloadRequest): CommandSpec? {
        val match = CANONICAL_URL.matchEntire(request.url) ?: return null
        if (match.groupValues[1] != request.videoId) return null
        val container = request.formatChoice.container
        if (container != "mp4" && container != "m4a" && container != "mp3") return null
        if (!SAFE_SELECTOR.matches(request.selector)) return null
        if (request.sort != null && !SAFE_SORT.matches(request.sort)) return null
        if (request.audioFormat != null && request.audioFormat !in SAFE_AUDIO_FORMAT) return null
        if (request.formatChoice.kind == FormatKind.AUDIO) {
            if (container != "m4a" && container != "mp3") return null
            if (request.audioFormat != container) return null
            if (request.sort != null) return null
        } else {
            if (container != "mp4") return null
            if (request.audioFormat != null) return null
        }

        // Internal staging filename uses only the validated video ID, never the title (SEC-PATH-1).
        val outputTemplate = "${request.stagingDirPath}/grabyt_${request.videoId}.%(ext)s"

        val options = ArrayList<Pair<String, String?>>()
        for (flag in BASE_FLAGS) options += flag to null
        options += "-f" to request.selector
        if (request.sort != null) options += "-S" to request.sort
        if (request.audioFormat != null) {
            options += "-x" to null
            options += "--audio-format" to request.audioFormat
            options += "--audio-quality" to "0"
        }
        options += "-o" to outputTemplate
        options += "--progress" to null

        return CommandSpec(
            options = options,
            extraBeforeUrl = listOf("--"),
            url = request.url,
            outputTemplate = outputTemplate,
        )
    }

    /** Metadata probe: same safety flags, `--` then the single canonical URL last. */
    fun buildMetadata(url: String): CommandSpec? {
        CANONICAL_URL.matchEntire(url) ?: return null
        val options = BASE_FLAGS.map { it to null }
        return CommandSpec(
            options = options,
            extraBeforeUrl = listOf("--"),
            url = url,
            outputTemplate = "",
        )
    }
}
