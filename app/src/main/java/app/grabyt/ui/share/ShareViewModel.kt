package app.grabyt.ui.share

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.grabyt.appContainer
import app.grabyt.core.ErrorMapper
import app.grabyt.core.FormatSelector
import app.grabyt.core.ShareIntentParser
import app.grabyt.data.DownloadSources
import app.grabyt.data.FormatKindValues
import app.grabyt.engine.EngineResult
import app.grabyt.engine.FormatKind
import app.grabyt.service.DownloadService
import app.grabyt.ui.components.defaultQualityFor
import app.grabyt.ui.components.kindFromSettings
import app.grabyt.ui.components.normalizeQuality
import app.grabyt.ui.components.qualityFromSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class SharePhase { CHECKING, REJECTED, SHEET, AUTO }

data class ShareUiState(
    val phase: SharePhase = SharePhase.CHECKING,
    val rejectMessage: String? = null,
    val originalUrl: String = "",
    val canonicalUrl: String = "",
    val videoId: String = "",
    val metadataLoading: Boolean = false,
    val metadataError: String? = null,
    val title: String? = null,
    val durationSeconds: Long? = null,
    val thumbnailUrl: String? = null,
    val approxSizes: Map<String, Long> = emptyMap(),
    val kind: FormatKind = FormatKind.VIDEO,
    val quality: String = "720p",
    val remember: Boolean = false,
    val submitting: Boolean = false,
    val sheetError: String? = null,
)

sealed interface ShareEvent {
    data class Toast(val message: String) : ShareEvent
    data object Finish : ShareEvent
}

/**
 * State holder for the share overlay. Talks only to AppContainer (repository,
 * settings, engine interface) and starts DownloadService via its companion
 * helper. Holds the Application context through AndroidViewModel, never an Activity.
 */
class ShareViewModel(application: Application) : AndroidViewModel(application) {
    private val container get() = getApplication<Application>().appContainer

    private val _state = MutableStateFlow(ShareUiState())
    val state: StateFlow<ShareUiState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<ShareEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<ShareEvent> = _events.asSharedFlow()

    private var started = false
    private var wifiOnly = false

    /** Validates the share intent and either auto-enqueues or shows the sheet. */
    fun start(action: String?, mimeType: String?, text: String?, streamText: String?) {
        if (started) return
        started = true
        when (val parsed = ShareIntentParser.parse(action, mimeType, text, streamText)) {
            is ShareIntentParser.Result.Rejected -> {
                val message = when (parsed.reason) {
                    "too_long" -> "That text is too long to be a YouTube link."
                    else -> "No YouTube link found."
                }
                _state.update { it.copy(phase = SharePhase.REJECTED, rejectMessage = message) }
            }

            is ShareIntentParser.Result.Accepted -> {
                _state.update {
                    it.copy(
                        originalUrl = parsed.originalUrl,
                        canonicalUrl = parsed.canonicalUrl,
                        videoId = parsed.videoId,
                    )
                }
                viewModelScope.launch { prepare(parsed) }
            }
        }
    }

    private suspend fun prepare(parsed: ShareIntentParser.Result.Accepted) {
        val settings = runCatching { container.settingsStore.settings.first() }
            .getOrDefault(app.grabyt.data.AppSettings())
        wifiOnly = settings.wifiOnly
        val kind = kindFromSettings(settings.defaultFormat)
        val quality = qualityFromSettings(settings.defaultFormat, settings.defaultQuality)

        if (settings.autoDownloadOnShare) {
            _state.update { it.copy(phase = SharePhase.AUTO) }
            val result = enqueue(
                originalUrl = parsed.originalUrl,
                canonicalUrl = parsed.canonicalUrl,
                videoId = parsed.videoId,
                title = null,
                durationSeconds = null,
                kind = kind,
                quality = quality,
                autoDownload = true,
            )
            when (result) {
                is EnqueueResult.Started -> {
                    _state.update {
                        it.copy(
                            phase = SharePhase.REJECTED,
                            rejectMessage = "Download started",
                        )
                    }
                }

                is EnqueueResult.QueueFull -> {
                    _state.update {
                        it.copy(
                            phase = SharePhase.REJECTED,
                            rejectMessage = "Download queue is full. Finish or remove an item first.",
                        )
                    }
                }
            }
            return
        }

        _state.update {
            it.copy(phase = SharePhase.SHEET, kind = kind, quality = quality)
        }
        loadMetadata()
    }

    /** Resolves title/duration/thumbnail/sizes off the main thread; UI never blocks. */
    fun loadMetadata() {
        val url = _state.value.canonicalUrl
        if (url.isEmpty() || _state.value.metadataLoading) return
        viewModelScope.launch {
            _state.update { it.copy(metadataLoading = true, metadataError = null) }
            val result = withContext(Dispatchers.IO) {
                runCatching { container.engine.fetchMetadata(url) }
                    .getOrElse { EngineResult.Failure(ErrorMapper.fromCode(ErrorMapper.UNKNOWN_ERROR)) }
            }
            when (result) {
                is EngineResult.Success -> {
                    val meta = result.value
                    val sizes = LinkedHashMap<String, Long>()
                    for (format in meta.availableFormats) {
                        val size = format.approxSizeBytes?.takeIf { it > 0L } ?: continue
                        val key = if (format.kind == FormatKind.AUDIO) {
                            "AUDIO:${format.container.lowercase()}"
                        } else {
                            val label = format.resolution?.takeIf { it in FormatSelector.VIDEO_RESOLUTIONS }
                                ?: format.height?.let { FormatSelector.resolutionLabel(it) }
                            label?.let { "VIDEO:$it" }
                        } ?: continue
                        val previous = sizes[key]
                        if (previous == null || size > previous) sizes[key] = size
                    }
                    _state.update {
                        it.copy(
                            metadataLoading = false,
                            metadataError = null,
                            title = meta.title.trim().takeIf { t -> t.isNotEmpty() }?.take(300),
                            durationSeconds = meta.durationSeconds.takeIf { d -> d > 0L },
                            thumbnailUrl = meta.thumbnailUrl?.takeIf { u -> u.startsWith("https://") },
                            approxSizes = sizes,
                        )
                    }
                }

                is EngineResult.Failure -> {
                    _state.update {
                        it.copy(
                            metadataLoading = false,
                            metadataError = result.error.userFacingCopy.ifBlank { "Could not load video details." },
                            approxSizes = emptyMap(),
                        )
                    }
                }
            }
        }
    }

    fun selectFormat(kind: FormatKind, quality: String) {
        _state.update { it.copy(kind = kind, quality = normalizeQuality(kind, quality)) }
    }

    fun setRemember(value: Boolean) {
        _state.update { it.copy(remember = value) }
    }

    /** Enqueues the shared link with the chosen format, then asks the service to drain. */
    fun download() {
        val current = _state.value
        if (current.submitting || current.phase != SharePhase.SHEET) return
        _state.update { it.copy(submitting = true, sheetError = null) }
        viewModelScope.launch {
            if (current.remember) {
                runCatching {
                    container.settingsStore.setDefaultFormat(if (current.kind == FormatKind.AUDIO) "audio" else "video")
                    container.settingsStore.setDefaultQuality(current.quality)
                    container.settingsStore.setAutoDownloadOnShare(true)
                }
            }
            val result = enqueue(
                originalUrl = current.originalUrl,
                canonicalUrl = current.canonicalUrl,
                videoId = current.videoId,
                title = current.title,
                durationSeconds = current.durationSeconds,
                kind = current.kind,
                quality = current.quality,
                autoDownload = false,
            )
            when (result) {
                is EnqueueResult.Started -> {
                    _events.tryEmit(ShareEvent.Toast("Download started"))
                    _events.tryEmit(ShareEvent.Finish)
                }

                is EnqueueResult.QueueFull -> {
                    _state.update {
                        it.copy(
                            submitting = false,
                            sheetError = "Download queue is full (50 items). Finish or remove one first.",
                        )
                    }
                }
            }
        }
    }

    private sealed interface EnqueueResult {
        data object Started : EnqueueResult
        data object QueueFull : EnqueueResult
    }

    private suspend fun enqueue(
        originalUrl: String,
        canonicalUrl: String,
        videoId: String,
        title: String?,
        durationSeconds: Long?,
        kind: FormatKind,
        quality: String,
        autoDownload: Boolean,
    ): EnqueueResult {
        val app = getApplication<Application>()
        val audio = kind == FormatKind.AUDIO
        val normalizedQuality = normalizeQuality(kind, quality.ifBlank { defaultQualityFor(kind) })
        val id = runCatching {
            withContext(Dispatchers.IO) {
                container.repository.enqueue(
                    originalUrl = originalUrl,
                    normalizedUrl = canonicalUrl,
                    videoId = videoId,
                    title = title,
                    durationSeconds = durationSeconds,
                    formatKind = if (audio) FormatKindValues.AUDIO else FormatKindValues.VIDEO,
                    resolution = if (audio) null else normalizedQuality,
                    container = if (audio) normalizedQuality else FormatSelector.VIDEO_MP4,
                    source = DownloadSources.SHARE,
                    autoDownload = autoDownload,
                    wifiOnly = wifiOnly,
                )
            }
        }.getOrElse { -1L }
        if (id <= 0L) return EnqueueResult.QueueFull
        withContext(Dispatchers.Main) {
            DownloadService.start(app)
        }
        return EnqueueResult.Started
    }
}
