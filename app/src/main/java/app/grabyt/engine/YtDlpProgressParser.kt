package app.grabyt.engine

/**
 * Parses the human-readable progress line that `yt-dlp --newline` emits, e.g.
 * "[download]  12.3% of  10.50MiB at  1.00MiB/s ETA 00:09".
 * Pure Kotlin, no Android dependencies.
 */
object YtDlpProgressParser {
    data class Parsed(
        val totalBytes: Long? = null,
        val speedKbps: Double? = null,
        val etaSeconds: Long? = null,
    )

    private val TOTAL = Regex("of\\s+([0-9]+(?:\\.[0-9]+)?)\\s*([KMGTP]?i?B)", RegexOption.IGNORE_CASE)
    private val SPEED = Regex("at\\s+([0-9]+(?:\\.[0-9]+)?)\\s*([KMGTP]?i?B)/s", RegexOption.IGNORE_CASE)
    private val ETA = Regex("ETA\\s+(\\d+):(\\d{2})(?::(\\d{2}))?")

    private fun unitMultiplier(unit: String): Double = when (unit.uppercase()) {
        "B" -> 1.0
        "KB" -> 1_000.0
        "KIB" -> 1024.0
        "MB" -> 1_000_000.0
        "MIB" -> 1024.0 * 1024.0
        "GB" -> 1_000_000_000.0
        "GIB" -> 1024.0 * 1024.0 * 1024.0
        "TB" -> 1_000_000_000_000.0
        "TIB" -> 1024.0 * 1024.0 * 1024.0 * 1024.0
        else -> 1.0
    }

    fun parse(line: String): Parsed {
        val total = TOTAL.find(line)?.let { m ->
            val value = m.groupValues[1].toDoubleOrNull() ?: return@let null
            (value * unitMultiplier(m.groupValues[2])).toLong().takeIf { it > 0 }
        }
        val speedKbps = SPEED.find(line)?.let { m ->
            val value = m.groupValues[1].toDoubleOrNull() ?: return@let null
            // Speed in kibibytes per second reported to the UI as "KB/s".
            (value * unitMultiplier(m.groupValues[2]) / 1024.0).takeIf { it >= 0 }
        }
        val etaSeconds = ETA.find(line)?.let { m ->
            val a = m.groupValues[1].toLongOrNull() ?: return@let null
            val b = m.groupValues[2].toLongOrNull() ?: return@let null
            val c = m.groupValues[3].toLongOrNull()
            if (c == null) a * 60 + b else a * 3600 + b * 60 + c
        }
        return Parsed(totalBytes = total, speedKbps = speedKbps, etaSeconds = etaSeconds)
    }
}
