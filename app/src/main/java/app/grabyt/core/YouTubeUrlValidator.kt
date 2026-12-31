package app.grabyt.core

import java.net.URI

/**
 * Strict YouTube URL allowlist and canonicalizer (SECURITY.md SEC-URL-1/2, AC-01).
 * Pure Kotlin so it is exercised directly by JVM unit tests and shared by the
 * share parser, engine and service.
 */
object YouTubeUrlValidator {
    const val MAX_URL_LENGTH = 2048
    const val CANONICAL_PREFIX = "https://www.youtube.com/watch?v="

    private val ALLOWED_HOSTS = setOf(
        "youtube.com",
        "www.youtube.com",
        "m.youtube.com",
        "music.youtube.com",
        "youtu.be",
    )
    private val VIDEO_ID = Regex("^[A-Za-z0-9_-]{11}$")
    private val SHORTS_PATH = Regex("^/shorts/([A-Za-z0-9_-]{11})$")

    sealed class Result {
        data class Valid(
            val original: String,
            val canonical: String,
            val videoId: String,
        ) : Result()

        data class Invalid(val reason: String) : Result()
    }

    /** Convenience for callers that only need the canonical URL or null. */
    fun canonicalize(raw: String?): String? = (validate(raw) as? Result.Valid)?.canonical

    fun validate(raw: String?): Result {
        if (raw == null) return Result.Invalid("empty")
        val original = raw.trim()
        if (original.isEmpty()) return Result.Invalid("empty")
        if (raw.length > MAX_URL_LENGTH || original.length > MAX_URL_LENGTH) {
            return Result.Invalid("too_long")
        }
        if (!original.startsWith("https://")) return Result.Invalid("scheme")
        for (ch in original) {
            if (ch.code < 0x20 || ch.code == 0x7F) return Result.Invalid("control_char")
            if (ch.isWhitespace()) return Result.Invalid("whitespace")
            if (ch == '\\') return Result.Invalid("backslash")
            if (ch.code > 0x7E) return Result.Invalid("non_ascii")
        }
        val uri = try {
            URI(original)
        } catch (_: Exception) {
            return Result.Invalid("malformed")
        }
        if (uri.scheme != "https") return Result.Invalid("scheme")
        if (uri.rawUserInfo != null || original.substringAfter("https://").substringBefore('/').contains('@')) {
            return Result.Invalid("userinfo")
        }
        val host = uri.host?.lowercase() ?: return Result.Invalid("host")
        if (host !in ALLOWED_HOSTS) return Result.Invalid("host")
        // Port must be omitted or the default HTTPS port; nothing else is accepted.
        if (uri.port != -1 && uri.port != 443) return Result.Invalid("port")
        val authority = original.substringAfter("https://").substringBefore('/').substringBefore('?').substringBefore('#')
        if (authority != host && authority != "$host:443") return Result.Invalid("authority")

        val path = uri.rawPath ?: return Result.Invalid("path")
        val id: String = if (host == "youtu.be") {
            val m = Regex("^/([A-Za-z0-9_-]{11})$").matchEntire(path)
                ?: return Result.Invalid("path")
            m.groupValues[1]
        } else {
            when {
                path == "/watch" -> extractWatchId(uri.rawQuery) ?: return Result.Invalid("video_id")
                else -> {
                    val m = SHORTS_PATH.matchEntire(path) ?: return Result.Invalid("path")
                    m.groupValues[1]
                }
            }
        }
        if (!VIDEO_ID.matches(id)) return Result.Invalid("video_id")
        return Result.Valid(
            original = original,
            canonical = CANONICAL_PREFIX + id,
            videoId = id,
        )
    }

    /** Exactly one non-empty `v` parameter with a valid 11-character ID. Other params ignored. */
    private fun extractWatchId(rawQuery: String?): String? {
        if (rawQuery.isNullOrEmpty()) return null
        var found: String? = null
        var count = 0
        for (part in rawQuery.split('&')) {
            if (part.isEmpty()) continue
            val key = part.substringBefore('=')
            if (key == "v") {
                count++
                if (count > 1) return null
                found = part.substringAfter('=', "")
            }
        }
        return found?.takeIf { VIDEO_ID.matches(it) }
    }
}
