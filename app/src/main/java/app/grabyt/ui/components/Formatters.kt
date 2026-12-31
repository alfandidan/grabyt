package app.grabyt.ui.components

import app.grabyt.data.DownloadItemEntity
import app.grabyt.data.FormatKindValues
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/** Human-readable size using binary units, e.g. "48.2 MB". */
fun formatBytes(bytes: Long?): String {
    if (bytes == null || bytes <= 0L) return "—"
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var index = 0
    while (value >= 1024.0 && index < units.lastIndex) {
        value /= 1024.0
        index++
    }
    return if (index == 0) {
        "${value.toLong()} ${units[index]}"
    } else {
        String.format(Locale.US, "%.1f %s", value, units[index])
    }
}

/** Duration or ETA as m:ss, e.g. "3:42" or "1:02:07". */
fun formatDuration(seconds: Long?): String {
    if (seconds == null || seconds < 0L) return "—"
    val total = seconds
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%d:%02d", m, s)
}

fun formatEta(seconds: Long?): String {
    if (seconds == null || seconds < 0L) return "—"
    return formatDuration(seconds)
}

fun formatDate(epochMs: Long?): String {
    if (epochMs == null || epochMs <= 0L) return "—"
    return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale.getDefault())
        .format(Date(epochMs))
}

fun formatSpeed(bytesPerSecond: Double?): String {
    if (bytesPerSecond == null || bytesPerSecond <= 0.0 || bytesPerSecond.isNaN() || bytesPerSecond.isInfinite()) {
        return "—"
    }
    return formatBytes(bytesPerSecond.toLong()) + "/s"
}

/** "MP4 · 720p" or "M4A" style badge text for a row. */
fun formatBadge(item: DownloadItemEntity): String {
    val container = (item.container ?: if (item.formatKind == FormatKindValues.AUDIO) "m4a" else "mp4").uppercase(Locale.US)
    val resolution = item.resolution?.takeIf { it.isNotBlank() }
    return if (item.formatKind == FormatKindValues.AUDIO || resolution == null) container else "$container · $resolution"
}

/** Plain-language status label. Never includes raw engine output. */
fun statusLabel(status: String): String = when (status) {
    "QUEUED" -> "Queued"
    "RESOLVING" -> "Preparing…"
    "DOWNLOADING" -> "Downloading"
    "MERGING" -> "Merging audio & video…"
    "SAVING" -> "Saving…"
    "PAUSED" -> "Paused"
    "FAILED" -> "Failed"
    "COMPLETED" -> "Completed"
    "CANCELLED" -> "Cancelled"
    else -> "Waiting"
}

fun progressPercent(item: DownloadItemEntity): Int? {
    val total = item.bytesTotal ?: return null
    if (total <= 0L) return null
    return ((item.bytesTransferred.toDouble() / total.toDouble()) * 100.0).toInt().coerceIn(0, 100)
}

fun approxSizeLabel(bytesPerSecond: Long?): String = if (bytesPerSecond == null || bytesPerSecond <= 0L) "—" else "≈ " + formatBytes(bytesPerSecond)

fun isNearlyEqual(a: Double, b: Double): Boolean = abs(a - b) < 0.0001
