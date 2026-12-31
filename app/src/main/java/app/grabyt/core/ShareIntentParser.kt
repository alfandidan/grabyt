package app.grabyt.core

/**
 * Pure share-intent validation (SECURITY.md SEC-URL-4, AC-03). The Activity only
 * extracts raw strings and hands them here; every intent is treated as hostile.
 */
object ShareIntentParser {
    const val ACTION_SEND = "android.intent.action.SEND"
    const val MIME_TEXT_PLAIN = "text/plain"
    const val MAX_TEXT_LENGTH = 2048

    sealed class Result {
        data class Accepted(
            val rawText: String,
            val originalUrl: String,
            val canonicalUrl: String,
            val videoId: String,
        ) : Result()

        data class Rejected(val reason: String) : Result()
    }

    fun isSupportedAction(action: String?): Boolean = action == ACTION_SEND

    fun parse(action: String?, mimeType: String?, text: String?, streamText: String? = null): Result {
        if (!isSupportedAction(action)) return Result.Rejected("unsupported_action")
        if (mimeType != MIME_TEXT_PLAIN) return Result.Rejected("unsupported_mime")
        // EXTRA_STREAM is only accepted when it is itself a URL string, per SPEC §3.
        val candidate = when {
            !text.isNullOrBlank() -> text
            !streamText.isNullOrBlank() -> streamText
            else -> return Result.Rejected("empty")
        }
        if (candidate.length > MAX_TEXT_LENGTH) return Result.Rejected("too_long")
        val trimmed = candidate.trim()
        if (trimmed.isEmpty()) return Result.Rejected("empty")
        if (trimmed.any { it.isWhitespace() }) return Result.Rejected("multiple_or_prose")
        return try {
            matchRejected(
                fileSchemes = Regex("(?i)^(file|content|javascript|data|intent):").containsMatchIn(trimmed),
                canonical = YouTubeUrlValidator.validate(trimmed),
            )
        } catch (_: Exception) {
            Result.Rejected("malformed")
        }
    }

    private fun matchRejected(fileSchemes: Boolean, canonical: YouTubeUrlValidator.Result): Result {
        if (fileSchemes) return Result.Rejected("scheme")
        return when (canonical) {
            is YouTubeUrlValidator.Result.Valid -> Result.Accepted(
                rawText = canonical.original,
                originalUrl = canonical.original,
                canonicalUrl = canonical.canonical,
                videoId = canonical.videoId,
            )
            is YouTubeUrlValidator.Result.Invalid -> Result.Rejected(canonical.reason)
        }
    }
}
