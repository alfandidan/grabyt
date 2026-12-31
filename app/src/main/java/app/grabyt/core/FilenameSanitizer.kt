package app.grabyt.core

import java.text.Normalizer

/**
 * Final display-name sanitizer and collision policy (SECURITY.md SEC-PATH-3/4, AC-05/06).
 * Pure Kotlin. Internal staging names never come from titles (SEC-PATH-1).
 */
object FilenameSanitizer {
    const val MAX_CHARS = 120
    const val MAX_BYTES = 180
    const val MAX_COLLISION_INDEX = 9999

    /** Fixed extension map. The extractor never chooses the extension. */
    val MEDIA_EXTENSIONS: Map<String, String> = mapOf(
        "mp4" to ".mp4",
        "m4a" to ".m4a",
        "mp3" to ".mp3",
    )

    private val RESERVED = Regex("[/\\\\:*?\"<>|]")
    private val WHITESPACE = Regex("\\s+")
    private val DOT_RUNS = Regex("\\.{2,}")
    private val WINDOWS_DEVICE = Regex("^(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])$", RegexOption.IGNORE_CASE)
    private val URL_LIKE = Regex("(?i)\\b[a-z][a-z0-9+.-]*://[^\\s]+")
    private val BARE_HOST = Regex("(?i)\\b(?:www\\.|m\\.|music\\.)?(?:youtube\\.com|youtu\\.be|googlevideo\\.com)/[^\\s]*")
    private val SENSITIVE_PARAM = Regex(
        "(?i)\\b(signature|sig|token|access_token|expire|expires|expiry|ip|ei|ns|mn|ms|mv|mvi|pl|sparams|begin|pot|key|api_key|secret|password|auth|cookie)\\s*[=:]\\s*[^\\s&;,\"']+"
    )

    fun extensionFor(container: String): String = MEDIA_EXTENSIONS[container] ?: ".mp4"

    /** True if the code point is a control or bidi override/isolate character. */
    private fun isUnsafeCodePoint(cp: Int): Boolean {
        if (Character.getType(cp) == Character.CONTROL.toInt()) return true
        if (cp == 0x061C || cp == 0x200E || cp == 0x200F) return true
        if (cp in 0x202A..0x202E) return true
        if (cp in 0x2066..0x2069) return true
        if (cp == 0xFEFF) return true
        return false
    }

    /** Cleaned, unbounded base name derived from an untrusted title. */
    private fun cleanBase(title: String?, videoId: String): String {
        var text = Normalizer.normalize(title ?: "", Normalizer.Form.NFKC)
        // Never carry URL / query / token fragments from the title into a filename.
        text = URL_LIKE.replace(text, " ")
        text = BARE_HOST.replace(text, " ")
        text = SENSITIVE_PARAM.replace(text, " ")
        val cleaned = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            if (isUnsafeCodePoint(cp)) continue
            cleaned.appendCodePoint(cp)
        }
        var s = RESERVED.replace(cleaned.toString(), " ")
        s = DOT_RUNS.replace(s, " ")
        s = WHITESPACE.replace(s, " ").trim { it == ' ' || it == '.' }
        if (s == "." || s == ".." || WINDOWS_DEVICE.matches(s) || WINDOWS_DEVICE.matches(s.substringBefore('.'))) {
            s = ""
        }
        if (s.isEmpty()) s = "video_${safeId(videoId)}"
        return s
    }

    /** Base display name without extension, already bounded for suffix + extension. */
    fun sanitizeBaseName(title: String?, videoId: String): String =
        capForExtension(
            cleanBase(title, videoId),
            ".mp4",
            reserveChars = suffixReserveChars(MAX_COLLISION_INDEX),
            reserveBytes = suffixReserveBytes(MAX_COLLISION_INDEX),
        )

    /** Full final display name: bounded base + fixed extension from the container map. */
    fun displayName(title: String?, container: String, videoId: String): String {
        val ext = extensionFor(container)
        return capForExtension(
            cleanBase(title, videoId),
            ext,
            reserveChars = suffixReserveChars(MAX_COLLISION_INDEX),
            reserveBytes = suffixReserveBytes(MAX_COLLISION_INDEX),
        ) + ext
    }

    /**
     * Returns a collision-safe full name. [exists] is called with each candidate
     * starting with the plain name, then `name (2).ext`, `name (3).ext`, ...
     */
    fun uniqueDisplayName(
        title: String?,
        container: String,
        videoId: String,
        exists: (String) -> Boolean,
    ): String {
        val ext = extensionFor(container)
        val plain = displayName(title, container, videoId)
        if (!exists(plain)) return plain
        val base = plain.removeSuffix(ext)
        for (index in 2..MAX_COLLISION_INDEX) {
            val suffix = " ($index)"
            val capped = capForExtension(
                base,
                ext,
                reserveChars = suffix.length,
                reserveBytes = suffix.toByteArray(Charsets.UTF_8).size,
            )
            val candidate = capped + suffix + ext
            if (!exists(candidate)) return candidate
        }
        throw IllegalStateException("No free filename available")
    }

    /** Internal staging base name: only the validated video ID, never the title. */
    fun internalBaseName(videoId: String): String = "grabyt_" + safeId(videoId)

    private fun safeId(videoId: String): String =
        videoId.takeIf { Regex("^[A-Za-z0-9_-]{11}$").matches(it) } ?: "unknown"

    private fun suffixReserveChars(index: Int): Int = " ($index)".length
    private fun suffixReserveBytes(index: Int): Int = " ($index)".toByteArray(Charsets.UTF_8).size

    /** Truncate on code-point boundaries so base + ext (+ suffix reserve) fits both caps. */
    private fun capForExtension(base: String, ext: String, reserveChars: Int, reserveBytes: Int): String {
        val extChars = ext.length
        val extBytes = ext.toByteArray(Charsets.UTF_8).size
        val maxChars = MAX_CHARS - extChars - reserveChars
        val maxBytes = MAX_BYTES - extBytes - reserveBytes
        var s = base
        if (s.length > maxChars) {
            s = s.take(maxChars)
            if (s.isNotEmpty() && Character.isHighSurrogate(s.last())) s = s.dropLast(1)
        }
        while (s.isNotEmpty() && s.toByteArray(Charsets.UTF_8).size > maxBytes) {
            val cp = s.codePointBefore(s.length)
            s = s.dropLast(Character.charCount(cp))
        }
        s = s.trimEnd { it == ' ' || it == '.' }
        if (s.isEmpty()) s = "video"
        return s
    }
}
