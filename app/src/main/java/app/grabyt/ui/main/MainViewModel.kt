package app.grabyt.ui.main

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.grabyt.appContainer
import app.grabyt.core.ErrorMapper
import app.grabyt.core.FormatSelector
import app.grabyt.core.YouTubeUrlValidator
import app.grabyt.data.AppSettings
import app.grabyt.data.DownloadItemEntity
import app.grabyt.data.DownloadItemTypes
import app.grabyt.data.DownloadSources
import app.grabyt.data.FormatKindValues
import app.grabyt.engine.EngineResult
import app.grabyt.engine.FormatKind
import app.grabyt.service.DownloadService
import app.grabyt.ui.components.defaultQualityFor
import app.grabyt.ui.components.normalizeQuality
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class MainTab { DOWNLOADS, HISTORY, SETTINGS }

sealed interface MainEvent {
    data class LaunchIntent(val intent: Intent) : MainEvent
    data class Toast(val message: String) : MainEvent
}

sealed interface EngineUpdateState {
    data object Idle : EngineUpdateState
    data object Updating : EngineUpdateState
    data class Message(val text: String, val success: Boolean) : EngineUpdateState
}

data class MainUiState(
    val tab: MainTab = MainTab.DOWNLOADS,
    val downloads: List<DownloadItemEntity> = emptyList(),
    val history: List<DownloadItemEntity> = emptyList(),
    val historyQuery: String = "",
    val settings: AppSettings = AppSettings(),
    val clipboardUrl: String? = null,
    val engineVersion: String? = null,
    val engineUpdate: EngineUpdateState = EngineUpdateState.Idle,
    val loading: Boolean = true,
)

data class EnqueueOutcome(val success: Boolean, val message: String? = null)

/**
 * State holder for the three-tab app. It observes Room + DataStore, calls only
 * AppContainer helpers and DownloadService companion actions, and forwards
 * MediaStorage chooser intents to the Activity through [events].
 */
class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val container get() = getApplication<Application>().appContainer

    private val tab = MutableStateFlow(MainTab.DOWNLOADS)
    private val query = MutableStateFlow("")
    private val clipboardUrl = MutableStateFlow<String?>(null)
    private val dismissedClipboard = MutableStateFlow<String?>(null)
    private val engineVersion = MutableStateFlow<String?>(null)
    private val engineUpdate = MutableStateFlow<EngineUpdateState>(EngineUpdateState.Idle)

    private val downloadsFlow = container.repository.observeDownloads()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val settingsFlow = container.settingsStore.settings
        .catch { emit(AppSettings()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    private val historyResult = combine(downloadsFlow, query) { items, q ->
        val needle = q.trim().lowercase()
        val completed = items
            .filter { it.status == "COMPLETED" || it.itemType == DownloadItemTypes.HISTORY }
            .sortedByDescending { it.completedAt ?: it.updatedAt }
        if (needle.isEmpty()) completed else completed.filter { item ->
            item.title?.lowercase()?.contains(needle) == true ||
                item.normalizedUrl.lowercase().contains(needle) ||
                item.originalUrl.lowercase().contains(needle) ||
                item.videoId?.lowercase() == needle
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val baseState: Flow<MainUiState> = combine(
        tab,
        downloadsFlow,
        historyResult,
        query,
        settingsFlow,
    ) { currentTab, downloads, history, q, settings ->
        MainUiState(
            tab = currentTab,
            downloads = downloads,
            history = history,
            historyQuery = q,
            settings = settings,
            loading = false,
        )
    }

    private val clipboardFlow: Flow<String?> = combine(clipboardUrl, dismissedClipboard) { clip, dismissed ->
        if (clip != null && clip != dismissed) clip else null
    }

    private val engineFlow: Flow<Pair<String?, EngineUpdateState>> = combine(engineVersion, engineUpdate) { version, update ->
        version to update
    }

    val state: StateFlow<MainUiState> = baseState
        .combine(clipboardFlow) { base, clip -> base.copy(clipboardUrl = clip) }
        .combine(engineFlow) { base, engine ->
            base.copy(engineVersion = engine.first ?: base.settings.engineVersion, engineUpdate = engine.second)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, MainUiState())

    private val _events = MutableSharedFlow<MainEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<MainEvent> = _events.asSharedFlow()

    private var engineVersionLoaded = false

    /** Called when the app is visible; only checks a valid YouTube link (SEC-CLIP-1). */
    fun refreshClipboard(rawClipboardText: String?) {
        val candidate = rawClipboardText?.trim()?.takeIf { it.isNotEmpty() && it.length <= YouTubeUrlValidator.MAX_URL_LENGTH }
        val canonical = candidate?.let { YouTubeUrlValidator.canonicalize(it) }
        if (canonical == null) {
            clipboardUrl.value = null
        } else if (canonical != dismissedClipboard.value) {
            clipboardUrl.value = canonical
        }
    }

    fun dismissClipboard() {
        dismissedClipboard.value = clipboardUrl.value
        clipboardUrl.value = null
    }

    fun selectTab(value: MainTab) {
        tab.value = value
    }

    fun setHistoryQuery(value: String) {
        query.value = value
    }

    /** Enqueue synchronously in a coroutine and report failure through state, for the dialog. */
    fun enqueueFromDialog(
        originalUrl: String,
        canonicalUrl: String,
        videoId: String,
        kind: FormatKind,
        quality: String,
        source: String = DownloadSources.PASTE,
        onResult: (EnqueueOutcome) -> Unit,
    ) {
        val current = state.value
        val audio = kind == FormatKind.AUDIO
        val normalizedQuality = normalizeQuality(kind, quality.ifBlank { defaultQualityFor(kind) })
        viewModelScope.launch {
            val id = runCatching {
                withContext(Dispatchers.IO) {
                    container.repository.enqueue(
                        originalUrl = originalUrl,
                        normalizedUrl = canonicalUrl,
                        videoId = videoId,
                        title = null,
                        durationSeconds = null,
                        formatKind = if (audio) FormatKindValues.AUDIO else FormatKindValues.VIDEO,
                        resolution = if (audio) null else normalizedQuality,
                        container = if (audio) normalizedQuality else FormatSelector.VIDEO_MP4,
                        source = source,
                        autoDownload = false,
                        wifiOnly = current.settings.wifiOnly,
                    )
                }
            }.getOrElse { -1L }
            if (id <= 0L) {
                onResult(
                    EnqueueOutcome(
                        false,
                        "Download queue is full (${app.grabyt.data.DownloadRepository.MAX_QUEUE_SIZE} items). Finish or remove one first.",
                    )
                )
            } else {
                val started = DownloadService.start(getApplication())
                onResult(EnqueueOutcome(true, null))
                _events.tryEmit(MainEvent.Toast(if (started) "Download added to queue" else "Download queued"))
                tab.value = MainTab.DOWNLOADS
            }
        }
    }

    fun pause(item: DownloadItemEntity) {
        DownloadService.pause(getApplication(), item.id)
    }

    fun resume(item: DownloadItemEntity) {
        DownloadService.resume(getApplication(), item.id)
    }

    fun cancel(item: DownloadItemEntity) {
        DownloadService.cancel(getApplication(), item.id)
    }

    fun retry(item: DownloadItemEntity) {
        DownloadService.retry(getApplication(), item.id)
    }

    fun remove(item: DownloadItemEntity) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { runCatching { container.repository.delete(item.id) } }
        }
    }

    fun openItem(item: DownloadItemEntity) {
        if (item.status != "COMPLETED") {
            _events.tryEmit(MainEvent.Toast("This download is not ready to open yet."))
            return
        }
        val intent = container.mediaStorage.buildOpenIntent(item.outputUri, item.container)
        if (intent == null) {
            _events.tryEmit(MainEvent.Toast("File is missing or no longer accessible."))
        } else {
            _events.tryEmit(MainEvent.LaunchIntent(intent))
        }
    }

    fun shareItem(item: DownloadItemEntity) {
        if (item.status != "COMPLETED") {
            _events.tryEmit(MainEvent.Toast("This download is not ready to share yet."))
            return
        }
        val intent = container.mediaStorage.buildShareIntent(item.outputUri, item.container, item.title)
        if (intent == null) {
            _events.tryEmit(MainEvent.Toast("File is missing or no longer accessible."))
        } else {
            _events.tryEmit(MainEvent.LaunchIntent(intent))
        }
    }

    fun redownload(item: DownloadItemEntity) {
        viewModelScope.launch {
            val id = withContext(Dispatchers.IO) {
                runCatching { container.repository.redownload(item.id) }.getOrElse { -1L }
            }
            if (id <= 0L) {
                _events.tryEmit(MainEvent.Toast("Download queue is full or this item no longer exists."))
                return@launch
            }
            DownloadService.start(getApplication())
            _events.tryEmit(MainEvent.Toast("Added to download queue"))
            tab.value = MainTab.DOWNLOADS
        }
    }

    /** Delete a history row, optionally removing the exported local file first. */
    fun deleteItem(item: DownloadItemEntity, deleteLocalFile: Boolean, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                if (deleteLocalFile && !item.outputUri.isNullOrBlank()) {
                    val tree = settingsFlow.value.safTreeUri
                    runCatching { container.mediaStorage.deleteOutput(item.outputUri, tree) }
                }
                runCatching { container.repository.delete(item.id) }
            }
            onDone()
            _events.tryEmit(
                MainEvent.Toast(
                    if (deleteLocalFile) "Removed from history and deleted file" else "Removed from history"
                )
            )
        }
    }

    fun deleteAllHistory(onDone: () -> Unit = {}) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { runCatching { container.repository.deleteAllHistory() } }
            onDone()
            _events.tryEmit(MainEvent.Toast("History cleared"))
        }
    }

    fun setDefaultFormat(kind: FormatKind, quality: String) {
        val normalized = normalizeQuality(kind, quality)
        viewModelScope.launch {
            container.settingsStore.setDefaultFormat(if (kind == FormatKind.AUDIO) "audio" else "video")
            container.settingsStore.setDefaultQuality(normalized)
            _events.tryEmit(MainEvent.Toast("Default format saved"))
        }
    }

    fun setAutoDownloadOnShare(value: Boolean) {
        viewModelScope.launch { container.settingsStore.setAutoDownloadOnShare(value) }
    }

    fun setWifiOnly(value: Boolean) {
        viewModelScope.launch { container.settingsStore.setWifiOnly(value) }
    }

    /** Persists a SAF tree picked by the user and releases every older grant. */
    fun setSafTreeUri(treeUri: String?) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                if (treeUri == null) {
                    runCatching { container.settingsStore.setSafTreeUri(null) }
                    container.mediaStorage.releaseOtherTreePermissions(null)
                    true
                } else {
                    val persisted = container.mediaStorage.persistTreePermission(treeUri)
                    if (persisted) {
                        container.settingsStore.setSafTreeUri(treeUri)
                        container.mediaStorage.releaseOtherTreePermissions(treeUri)
                    }
                    persisted
                }
            }
            _events.tryEmit(
                MainEvent.Toast(
                    when {
                        treeUri == null -> "Using default storage folders"
                        ok -> "Save folder updated"
                        else -> "Could not keep access to that folder"
                    }
                )
            )
        }
    }

    /** Current engine version (also cached in settings). */
    fun loadEngineVersion(force: Boolean = false) {
        if (engineVersionLoaded && !force) return
        engineVersionLoaded = true
        viewModelScope.launch {
            val version = withContext(Dispatchers.IO) {
                runCatching { container.engine.engineVersion() }.getOrNull()
            }
            engineVersion.value = version
            if (!version.isNullOrBlank()) {
                runCatching { container.settingsStore.setEngineVersion(version) }
            }
        }
    }

    fun updateEngine() {
        if (engineUpdate.value == EngineUpdateState.Updating) return
        engineUpdate.value = EngineUpdateState.Updating
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { container.engine.updateEngine("stable") }
                    .getOrElse { EngineResult.Failure(ErrorMapper.fromCode(ErrorMapper.UPDATE_FAILED)) }
            }
            when (result) {
                is EngineResult.Success -> {
                    val update = result.value
                    val version = withContext(Dispatchers.IO) {
                        runCatching { container.engine.engineVersion() }.getOrNull()
                    } ?: update.newVersion
                    engineVersion.value = version
                    runCatching { container.settingsStore.setEngineVersion(version) }
                    engineUpdate.value = if (update.success) {
                        val versionLabel = version?.takeIf { it.isNotBlank() } ?: update.newVersion
                        EngineUpdateState.Message(
                            text = if (versionLabel != null) "Engine is up to date ($versionLabel)" else "Engine is up to date",
                            success = true,
                        )
                    } else {
                        EngineUpdateState.Message("Failed to update download engine. Try again.", success = false)
                    }
                }

                is EngineResult.Failure -> {
                    engineUpdate.value = EngineUpdateState.Message(
                        text = result.error.userFacingCopy.ifBlank { "Failed to update download engine." },
                        success = false,
                    )
                }
            }
        }
    }
}
