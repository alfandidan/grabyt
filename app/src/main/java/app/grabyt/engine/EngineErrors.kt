package app.grabyt.engine

/** Error codes shared by the engine and [app.grabyt.core.ErrorMapper]. */
object EngineErrorCodes {
    const val INVALID_URL = "INVALID_URL"
    const val OFFLINE_NO_WIFI = "OFFLINE_NO_WIFI"
    const val VIDEO_UNAVAILABLE = "VIDEO_UNAVAILABLE_PRIVATE_AGE_GATED"
    const val DISK_FULL = "DISK_FULL"
    const val FFMPEG_MERGE_ERROR = "FFMPEG_MERGE_ERROR"
    const val TIMEOUT = "TIMEOUT"
    const val ENGINE_OUTDATED = "ENGINE_OUTDATED"
    const val UPDATE_FAILED = "UPDATE_FAILED"
    const val STORAGE_PERMISSION_DENIED = "STORAGE_PERMISSION_DENIED"
    const val CANCELLED_BY_USER = "CANCELLED_BY_USER"
    const val UNKNOWN_ERROR = "UNKNOWN_ERROR"

    fun userCopy(code: String): String = when (code) {
        INVALID_URL -> "Invalid YouTube link."
        OFFLINE_NO_WIFI -> "No internet connection."
        VIDEO_UNAVAILABLE -> "Video unavailable (private, removed, or age-restricted)."
        DISK_FULL -> "Storage full. Free space or pick another folder."
        FFMPEG_MERGE_ERROR -> "Failed to merge video and audio."
        TIMEOUT -> "Download timed out. Try again."
        ENGINE_OUTDATED -> "Download engine outdated. Update engine."
        UPDATE_FAILED -> "Failed to update download engine."
        STORAGE_PERMISSION_DENIED -> "Storage permission denied."
        CANCELLED_BY_USER -> "Cancelled."
        else -> "Download failed. Try again."
    }

    fun isRecoverable(code: String): Boolean = when (code) {
        INVALID_URL, VIDEO_UNAVAILABLE, DISK_FULL, STORAGE_PERMISSION_DENIED, CANCELLED_BY_USER -> false
        else -> true
    }

    fun of(code: String, detail: String = ""): EngineError = EngineError(
        code = code,
        message = sanitizeDetail(detail).ifEmpty { userCopy(code) },
        recoverable = isRecoverable(code),
        userFacingCopy = userCopy(code),
    )

    private val URL_REGEX = Regex("(?i)\\b[a-z][a-z0-9+.-]*://[^\\s\"'<>]+")
    private val BARE_HOST = Regex("(?i)\\b(?:www\\.|m\\.|music\\.)?(?:youtube\\.com|youtu\\.be|googlevideo\\.com)/[^\\s\"'<>]*")
    private val SENSITIVE = Regex(
        "(?i)\\b(signature|sig|token|access_token|expire|expires|expiry|ip|ei|ns|mn|ms|mv|mvi|pl|sparams|begin|pot|key|api_key|secret|password|auth|cookie)\\s*[=:]\\s*[^\\s&;,\"']+"
    )
    private val AUTH_SCHEME = Regex("(?i)\\b(bearer|basic)\\s+[A-Za-z0-9._~+/=-]+")
    private val CONTROL = Regex("[\\p{Cc}\\p{Cf}]")

    /** Last line of defence: engine detail text never keeps URLs or token-like values. */
    fun sanitizeDetail(input: String?): String {
        if (input.isNullOrEmpty()) return ""
        var s = CONTROL.replace(input, " ")
        s = URL_REGEX.replace(s, "[link]")
        s = BARE_HOST.replace(s, "[link]")
        s = AUTH_SCHEME.replace(s, "auth [redacted]")
        s = SENSITIVE.replace(s, "$1=[redacted]")
        s = Regex("\\s+").replace(s, " ").trim()
        return if (s.length > 300) s.take(300) else s
    }

    /** Map raw yt-dlp stderr/output to a taxonomy code (never returns the raw text). */
    fun classifyText(raw: String, cancelled: Boolean = false): String {
        if (cancelled) return CANCELLED_BY_USER
        val text = raw.lowercase()
        return when {
            "invalid youtube link" in text || "unsupported url" in text -> INVALID_URL
            "private video" in text || "video unavailable" in text || "age-restricted" in text ||
                "age restricted" in text || "members-only" in text || "has been removed" in text ||
                "not available in your country" in text -> VIDEO_UNAVAILABLE
            "no space left on device" in text || "disk full" in text || "enospc" in text -> DISK_FULL
            "ffmpeg" in text && ("merge" in text || "merging" in text || "postprocessing" in text || "post-processing" in text) -> FFMPEG_MERGE_ERROR
            "timed out" in text || "timeout" in text -> TIMEOUT
            "permission denied" in text || "securityexception" in text || "eacces" in text -> STORAGE_PERMISSION_DENIED
            "network is unreachable" in text || "no such host" in text || "connection refused" in text ||
                "temporary failure in name resolution" in text || "name or service not known" in text -> OFFLINE_NO_WIFI
            "sign in to confirm" in text || "http error 403" in text || "requested format is not available" in text ||
                "nsig" in text || "player response" in text || "unable to extract" in text || "failed to extract" in text ->
                ENGINE_OUTDATED
            else -> UNKNOWN_ERROR
        }
    }
}
