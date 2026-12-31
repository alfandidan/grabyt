package app.grabyt.core

import app.grabyt.engine.FormatChoice
import app.grabyt.engine.FormatKind

/**
 * Fixed yt-dlp format selectors (SPEC §8, RESEARCH §6.4).
 * Video: MP4 (H.264 + M4A) with clean fallback to the best available <= height cap.
 * Audio: M4A (AAC) or MP3 (via FFmpeg transcode).
 */
object FormatSelector {
    const val VIDEO_MP4 = "mp4"
    const val AUDIO_M4A = "m4a"
    const val AUDIO_MP3 = "mp3"

    val VIDEO_RESOLUTIONS: List<String> = listOf("1080p", "720p", "480p", "360p")
    val AUDIO_CONTAINERS: List<String> = listOf(AUDIO_M4A, AUDIO_MP3)

    data class Selection(
        val selector: String,
        val sort: String?,
        val audioFormat: String?,
        val container: String,
        val kind: FormatKind,
    )

    fun heightFor(resolution: String?): Int = when (resolution?.lowercase()) {
        "1080p" -> 1080
        "720p" -> 720
        "480p" -> 480
        "360p" -> 360
        else -> 720
    }

    fun resolutionLabel(height: Int?): String = when {
        height == null || height <= 0 -> "720p"
        height >= 1080 -> "1080p"
        height >= 720 -> "720p"
        height >= 480 -> "480p"
        else -> "360p"
    }

    fun videoChoice(resolution: String?): FormatChoice {
        val cap = heightFor(resolution)
        return FormatChoice(
            formatId = "video_mp4_${cap}p",
            kind = FormatKind.VIDEO,
            container = VIDEO_MP4,
            resolution = "${cap}p",
            height = cap,
        )
    }

    fun audioChoice(container: String?): FormatChoice {
        val ext = if (container?.lowercase() == AUDIO_MP3) AUDIO_MP3 else AUDIO_M4A
        return FormatChoice(
            formatId = "audio_$ext",
            kind = FormatKind.AUDIO,
            container = ext,
            resolution = null,
            height = null,
        )
    }

    /** All choices offered in the share sheet: 1080/720/480/360 video, M4A and MP3 audio. */
    fun defaultChoices(): List<FormatChoice> =
        VIDEO_RESOLUTIONS.map { videoChoice(it) } + audioChoice(AUDIO_M4A) + audioChoice(AUDIO_MP3)

    /** Selector for an arbitrary FormatChoice from metadata or the UI. */
    fun forChoice(choice: FormatChoice): Selection {
        if (choice.kind == FormatKind.AUDIO || choice.container in AUDIO_CONTAINERS) {
            val ext = if (choice.container == AUDIO_MP3) AUDIO_MP3 else AUDIO_M4A
            return Selection(
                selector = "ba[ext=m4a]/ba",
                sort = null,
                audioFormat = ext,
                container = ext,
                kind = FormatKind.AUDIO,
            )
        }
        val cap = choice.height?.takeIf { it > 0 } ?: heightFor(choice.resolution)
        return Selection(
            selector = videoSelector(cap),
            sort = "vcodec:h264,acodec:m4a,ext:mp4:m4a",
            audioFormat = null,
            container = VIDEO_MP4,
            kind = FormatKind.VIDEO,
        )
    }

    fun videoSelector(heightCap: Int): String {
        val h = heightCap.coerceIn(144, 2160)
        return "bv*[height<=$h][vcodec^=avc][ext=mp4]+ba[ext=m4a]/" +
            "bv*[height<=$h][ext=mp4]+ba[ext=m4a]/" +
            "b[height<=$h][ext=mp4]/" +
            "bv*[height<=$h]+ba[ext=m4a]/" +
            "b[height<=$h]"
    }

    /** The format choice for a saved settings pair (default_format, default_quality). */
    fun fromSettings(defaultFormat: String?, defaultQuality: String?): FormatChoice =
        if (defaultFormat == "audio") {
            audioChoice(if (defaultQuality == AUDIO_MP3) AUDIO_MP3 else AUDIO_M4A)
        } else {
            videoChoice(defaultQuality)
        }
}
