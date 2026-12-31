package app.grabyt.core

import app.grabyt.engine.EngineError

/**
 * Maps raw engine failures to the small plain-language taxonomy (SPEC §7) and
 * strips URLs/tokens so nothing sensitive reaches Room, logs or the UI (SEC-DATA-2/3).
 */
object ErrorMapper {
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

    data class Definition(val code: String, val userFacingCopy: String, val recoverable: Boolean)

    private val definitions: Map<String, Definition> = listOf(
        Definition(INVALID_URL, "Invalid YouTube link.", false),
        Definition(OFFLINE_NO_WIFI, "No internet connection.", true),
        Definition(VIDEO_UNAVAILABLE, "Video unavailable (private, removed, or age-restricted).", false),
        Definition(DISK_FULL, "Storage full. Free space or pick another folder.", false),
        Definition(FFMPEG_MERGE_ERROR, "Failed to merge video and audio.", true),
        Definition(TIMEOUT, "Download timed out. Try again.", true),
        Definition(ENGINE_OUTDATED, "Download engine outdated. Update engine.", true),
        Definition(UPDATE_FAILED, "Failed to update download engine.", true),
        Definition(STORAGE_PERMISSION_DENIED, "Storage permission denied.", false),
        Definition(CANCELLED_BY_USER, "Cancelled.", false),
        Definition(UNKNOWN_ERROR, "Download failed. Try again.", true),
    ).associateBy { it.code }

    fun definition(code: String?): Definition = definitions[code] ?: definitions.getValue(UNKNOWN_ERROR)

    fun fromCode(code: String?, detail: String = ""): EngineError {
        val def = definition(code)
        return EngineError(
            code = def.code,
            message = redact(detail).ifEmpty { def.userFacingCopy },
            recoverable = def.recoverable,
            userFacingCopy = def.userFacingCopy,
        )
    }

    fun copyFor(code: String?): String = definition(code).userFacingCopy
    fun isRecoverable(code: String?): Boolean = definition(code).recoverable

    /**
     * Classify raw stderr/output from yt-dlp. [raw] is never returned verbatim:
     * only a short redacted detail is kept for diagnostics.
     */
    fun classify(raw: String, exitCode: Int = 1, cancelled: Boolean = false): EngineError {
        if (cancelled) return fromCode(CANCELLED_BY_USER)
        val text = raw.lowercase()
        val code = when {
            "invalid youtube link" in text || "unsupported url" in text -> INVALID_URL
            "private video" in text || "video unavailable" in text || "age-restricted" in text ||
                "age restricted" in text || "members-only" in text || "has been removed" in text ||
                "not available in your country" in text -> VIDEO_UNAVAILABLE
            "no space left on device" in text || "disk full" in text || "enospc" in text -> DISK_FULL
            "ffmpeg" in text && ("merge" in text || "merging" in text || "postprocessing" in text || "post-processing" in text) -> FFMPEG_MERGE_ERROR
            "timed out" in text || "timeout" in text -> TIMEOUT
            "permission denied" in text || "securityexception" in text || "eacces" in text -> STORAGE_PERMISSION_DENIED
            "network is unreachable" in text || "unable to download" in text && ("name or service" in text || "temporary failure" in text) ||
                "no such host" in text || "connection refused" in text -> OFFLINE_NO_WIFI
            "sign in to confirm" in text || "http error 403" in text || "requested format is not available" in text ||
                "nsig" in text || "player response" in text || "unable to extract" in text || "failed to extract" in text ->
                ENGINE_OUTDATED
            else -> UNKNOWN_ERROR
        }
        val detail = if (exitCode == 0) "" else "exit=$exitCode"
        return fromCode(code, detail)
    }

    private val URL_REGEX = Regex("(?i)\\b[a-z][a-z0-9+.-]*://[^\\s\"'<>]+")
    private val SENSITIVE_PARAM = Regex(
        "(?i)\\b(signature|sig|token|access_token|expire|expires|expiry|ip|ei|ns|mn|ms|mv|mvi|pl|sparams|begin|pot|key|api_key|secret|password|auth|cookie|set-cookie)\\s*[=:]\\s*[^\\s&;,\"']+"
    )
    private val BARE_YOUTUBE = Regex("(?i)\\b(?:www\\.|m\\.|music\\.)?(?:youtube\\.com|youtu\\.be|googlevideo\\.com)/[^\\s\"'<>]*")
    private val AUTH_SCHEME = Regex("(?i)\\b(bearer|basic)\\s+[A-Za-z0-9._~+/=-]+")
    private val CONTROL = Regex("[\\p{Cc}\\p{Cf}]")

    /** Remove URLs, query values and token-looking pairs from any diagnostic text. */
    fun redact(input: String?): String {
        if (input.isNullOrEmpty()) return ""
        var s = CONTROL.replace(input, " ")
        s = URL_REGEX.replace(s, "[link]")
        s = BARE_YOUTUBE.replace(s, "[link]")
        s = AUTH_SCHEME.replace(s, "auth [redacted]")
        s = SENSITIVE_PARAM.replace(s, "$1=[redacted]")
        s = Regex("\\s+").replace(s, " ").trim()
        return if (s.length > 300) s.take(300) else s
    }

    /** Safe single-line error text for Room (error_message) and notifications. */
    fun safeForPersistence(rawMessage: String?, code: String?): String {
        val cleaned = redact(rawMessage)
        return if (cleaned.isEmpty()) copyFor(code) else cleaned
    }

    /** Truncate untrusted display text (titles) for notifications. */
    fun truncateForNotification(title: String?, maxChars: Int = 60): String {
        val clean = CONTROL.replace(title ?: "", " ").replace(Regex("\\s+"), " ").trim()
        if (clean.isEmpty()) return "GrabYT"
        return if (clean.length <= maxChars) clean else clean.take(maxChars - 1).trimEnd() + "…"
    }
}
