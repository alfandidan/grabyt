package app.grabyt.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.grabyt.MainActivity
import app.grabyt.R
import app.grabyt.appContainer
import app.grabyt.core.DownloadStateMachine
import app.grabyt.core.ErrorMapper
import app.grabyt.core.FormatSelector
import app.grabyt.data.DownloadItemEntity
import app.grabyt.data.FormatKindValues
import app.grabyt.engine.Destination
import app.grabyt.engine.DestinationKind
import app.grabyt.engine.DownloadProgress
import app.grabyt.engine.DownloadRequest
import app.grabyt.engine.DownloadStatus
import app.grabyt.engine.DownloaderEngine
import app.grabyt.engine.EngineError
import app.grabyt.engine.EngineErrorCodes
import app.grabyt.engine.EngineResult
import app.grabyt.engine.FormatChoice
import app.grabyt.engine.FormatKind
import app.grabyt.data.DownloadRepository
import app.grabyt.data.SettingsStore
import app.grabyt.storage.MediaStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Foreground service (type dataSync) that drains the Room-backed queue one item at a
 * time: RESOLVING -> DOWNLOADING -> MERGING -> SAVING -> COMPLETED. Survives process
 * death via START_REDELIVER_INTENT + recovery of in-flight rows to QUEUED.
 */
class DownloadService : Service() {
    companion object {
        const val ACTION_START = "app.grabyt.action.START"
        const val ACTION_CANCEL = "app.grabyt.action.CANCEL"
        const val ACTION_PAUSE = "app.grabyt.action.PAUSE"
        const val ACTION_RETRY = "app.grabyt.action.RETRY"
        const val ACTION_RESUME = "app.grabyt.action.RESUME"

        private const val EXTRA_ITEM_ID = "item_id"
        private const val NOTIFICATION_ID = 1001
        private const val CHANNEL_ID = "grabyt_downloads"

        /** Starts the foreground service to drain the queue. Call from a visible Activity. */
        fun start(context: Context): Boolean = runCatching {
            val intent = Intent(context, DownloadService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(context, intent)
            true
        }.getOrDefault(false)

        /** Cancels an in-flight or queued item; staging files are deleted. */
        fun cancel(context: Context, itemId: Long): Boolean = sendAction(context, ACTION_CANCEL, itemId)

        /** Pauses the active item (kills yt-dlp, keeps staging cleanup) or marks queued as paused. */
        fun pause(context: Context, itemId: Long): Boolean = sendAction(context, ACTION_PAUSE, itemId)

        /** Retries a FAILED item (FAILED -> QUEUED) and starts draining the queue. */
        fun retry(context: Context, itemId: Long): Boolean = sendAction(context, ACTION_RETRY, itemId, foreground = true)

        /** Resumes a PAUSED item (PAUSED -> QUEUED) and starts draining the queue. */
        fun resume(context: Context, itemId: Long): Boolean = sendAction(context, ACTION_RESUME, itemId, foreground = true)

        private fun sendAction(context: Context, action: String, itemId: Long, foreground: Boolean = false): Boolean =
            runCatching {
                val intent = Intent(context, DownloadService::class.java)
                    .setAction(action)
                    .putExtra(EXTRA_ITEM_ID, itemId)
                if (foreground) ContextCompat.startForegroundService(context, intent)
                else context.startService(intent)
                true
            }.getOrDefault(false)
    }

    private lateinit var repository: DownloadRepository
    private lateinit var settingsStore: SettingsStore
    private lateinit var engine: DownloaderEngine
    private lateinit var storage: MediaStorage

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val processMutex = Mutex()
    private val workerRunning = AtomicBoolean(false)

    @Volatile private var activeItemId: Long? = null
    @Volatile private var activeTaskId: String? = null
    @Volatile private var activePercent: Int = 0
    @Volatile private var pauseRequested = false
    @Volatile private var timedOut = false
    @Volatile private var hadFailure = false

    private var workerJob: Job? = null
    private var notificationManager: NotificationManager? = null

    override fun onCreate() {
        super.onCreate()
        val container = applicationContext.appContainer
        repository = container.repository
        settingsStore = container.settingsStore
        engine = container.engine
        storage = container.mediaStorage
        notificationManager = getSystemService(NotificationManager::class.java)
        createChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        val itemId = intent?.getLongExtra(EXTRA_ITEM_ID, -1L) ?: -1L
        when (action) {
            ACTION_START -> {
                promoteToForeground(buildNotification("Preparing download…", null, ongoing = true))
                scope.launch { startQueue(cleanStaging = false) }
            }
            ACTION_RETRY -> {
                promoteToForeground(buildNotification("Preparing download…", null, ongoing = true))
                scope.launch {
                    retryItem(itemId)
                    startQueue(cleanStaging = false)
                }
            }
            ACTION_RESUME -> {
                promoteToForeground(buildNotification("Preparing download…", null, ongoing = true))
                scope.launch {
                    resumeItem(itemId)
                    startQueue(cleanStaging = false)
                }
            }
            ACTION_CANCEL -> {
                if (itemId > 0) scope.launch { cancelItem(itemId) }
                else stopSelf(startId)
            }
            ACTION_PAUSE -> {
                if (itemId > 0) scope.launch { pauseItem(itemId) }
                else stopSelf(startId)
            }
            else -> {
                // Unknown or missing action: ignore and stop promptly (SEC-MAN-2).
                stopSelf(startId)
                return START_NOT_STICKY
            }
        }
        return START_REDELIVER_INTENT
    }

    /**
     * Android 15+ dataSync quota reached. Kill the active engine process, persist the item
     * as PAUSED with TIMEOUT, clean staging, update the notification and stop promptly.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        timedOut = true
        val itemId = activeItemId
        val taskId = activeTaskId
        scope.launch {
            val theEngine = engine
            runCatching { theEngine.cancel(taskId ?: "") }
            if (itemId != null) {
                runCatching {
                    repository.markPaused(
                        itemId,
                        ErrorMapper.TIMEOUT,
                        ErrorMapper.copyFor(ErrorMapper.TIMEOUT),
                    )
                }
            }
            if (taskId != null) runCatching { storage.cleanupStaging(taskId) }
            workerJob?.cancel()
            runCatching {
                notificationManager?.notify(
                    NOTIFICATION_ID,
                    buildNotification(
                        text = "Paused because the background time limit was reached. Tap Retry to continue.",
                        progressPercent = null,
                        ongoing = false,
                        itemId = itemId,
                        showRetry = true,
                        title = "Download timed out",
                    ),
                )
            }
            runCatching { ServiceCompat.stopForeground(this@DownloadService, ServiceCompat.STOP_FOREGROUND_DETACH) }
            stopSelf(startId)
        }
    }

    override fun onDestroy() {
        val taskId = activeTaskId
        if (taskId != null) {
            // Best effort kill so no yt-dlp child outlives the service.
            runCatching { kotlinx.coroutines.runBlocking { engine.cancel(taskId) } }
        }
        workerJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun startQueue(cleanStaging: Boolean) {
        // No worker is running here, so any staging entry is orphaned from a dead process.
        if (cleanStaging || !workerRunning.get()) runCatching { storage.cleanupAllStaging() }
        runCatching { repository.recoverInterrupted() }
        processQueue()
    }

    private suspend fun processQueue() {
        if (!workerRunning.compareAndSet(false, true)) return
        try {
            while (!timedOut) {
                val next = repository.nextQueued() ?: break
                if (next.formatKind == FormatKindValues.AUDIO || next.status != "QUEUED") {
                    // Still process; guard only against malformed terminal rows.
                }
                processItem(next)
            }
        } finally {
            workerRunning.set(false)
            activeItemId = null
            activeTaskId = null
            if (timedOut) {
                // onTimeout already posted its notification and called stopSelf(startId).
                runCatching { stopSelf() }
            } else {
                finishForeground()
            }
        }
    }

    private suspend fun processItem(item: DownloadItemEntity) {
        activeItemId = item.id
        activePercent = 0
        pauseRequested = false
        hadFailure = false
        if (item.wifiOnly && !networkAllowed(wifiOnly = true)) {
            failItem(item.id, ErrorMapper.fromCode(ErrorMapper.OFFLINE_NO_WIFI))
            return
        }
        if (!networkAllowed(wifiOnly = item.wifiOnly)) {
            failItem(item.id, ErrorMapper.fromCode(ErrorMapper.OFFLINE_NO_WIFI))
            return
        }

        val container = (item.container ?: if (item.formatKind == FormatKindValues.AUDIO) "m4a" else "mp4")
            .takeIf { it in setOf("mp4", "m4a", "mp3") } ?: "mp4"
        val kind = if (item.formatKind == FormatKindValues.AUDIO) FormatKind.AUDIO else FormatKind.VIDEO
        val choice = if (kind == FormatKind.AUDIO) {
            FormatSelector.audioChoice(container)
        } else {
            val res = item.resolution ?: "720p"
            FormatChoice(
                formatId = "video_mp4_${FormatSelector.heightFor(res)}p",
                kind = FormatKind.VIDEO,
                container = "mp4",
                resolution = FormatSelector.resolutionLabel(FormatSelector.heightFor(res)),
                height = FormatSelector.heightFor(res),
            )
        }
        val selection = FormatSelector.forChoice(choice)
        val taskId = UUID.randomUUID().toString()
        activeTaskId = taskId
        val stagingDir: File = try {
            storage.stagingDir(taskId)
        } catch (e: Exception) {
            failItem(item.id, ErrorMapper.fromCode(ErrorMapper.STORAGE_PERMISSION_DENIED, "Staging unavailable"))
            return
        }
        val settings = runCatching { settingsStore.settings.first() }.getOrDefault(app.grabyt.data.AppSettings())
        val destination = if (!settings.safTreeUri.isNullOrBlank()) {
            Destination(DestinationKind.SAF_TREE, treeUri = settings.safTreeUri)
        } else {
            Destination(
                DestinationKind.MEDIA_STORE,
                relativeFolder = if (kind == FormatKind.VIDEO) SettingsStore.SAVE_VIDEO else SettingsStore.SAVE_AUDIO,
            )
        }

        val init = engine.initialize()
        if (init is EngineResult.Failure) {
            storage.cleanupStaging(taskId)
            failItem(item.id, ErrorMapper.fromCode(init.error.code, init.error.message))
            return
        }

        // QUEUED -> RESOLVING: probe metadata (also validates availability before downloading).
        repository.updateStatus(item.id, DownloadStatus.RESOLVING.name)
        postProgressNotification(item.title ?: "Preparing…", "Resolving metadata…", 0, indeterminate = true, status = DownloadStatus.RESOLVING)
        var title = item.title
        var duration = item.durationSeconds
        when (val meta = engine.fetchMetadata(item.normalizedUrl)) {
            is EngineResult.Success -> {
                if (!meta.value.title.isBlank()) title = meta.value.title
                if (meta.value.durationSeconds > 0) duration = meta.value.durationSeconds
                repository.updateMetadata(item.id, title, duration)
            }
            is EngineResult.Failure -> {
                storage.cleanupStaging(taskId)
                handleEngineFailure(item.id, meta.error)
                return
            }
        }
        if (pauseRequested || timedOut) {
            storage.cleanupStaging(taskId)
            return
        }
        if (!DownloadStateMachine.canTransition(DownloadStatus.RESOLVING, DownloadStatus.DOWNLOADING)) {
            storage.cleanupStaging(taskId)
            failItem(item.id, ErrorMapper.fromCode(ErrorMapper.UNKNOWN_ERROR, "Invalid state"))
            return
        }
        repository.updateStatus(item.id, DownloadStatus.DOWNLOADING.name)
        postProgressNotification(title ?: "Downloading", "Starting download…", 0, indeterminate = true, status = DownloadStatus.DOWNLOADING)

        val request = DownloadRequest(
            taskId = taskId,
            url = item.normalizedUrl,
            videoId = item.videoId ?: return failItemAfter(item.id, taskId, ErrorMapper.fromCode(ErrorMapper.INVALID_URL)),
            title = title ?: "video",
            formatChoice = selection.let {
                FormatChoice(formatId = choice.formatId, kind = it.kind, container = it.container, resolution = choice.resolution, height = choice.height)
            },
            selector = selection.selector,
            sort = selection.sort,
            audioFormat = selection.audioFormat,
            destination = destination,
            autoDownload = item.autoDownload,
            stagingDirPath = stagingDir.absolutePath,
            wifiOnly = item.wifiOnly,
        )

        val progressChannel = Channel<DownloadProgress>(Channel.CONFLATED)
        val updater = scope.launch {
            for (p in progressChannel) {
                activePercent = (p.bytesTransferred * 100 / (p.bytesTotal ?: 1)).toInt().coerceIn(0, 100)
                runCatching {
                    repository.updateProgress(
                        item.id,
                        if (p.status == DownloadStatus.MERGING) DownloadStatus.MERGING.name else DownloadStatus.DOWNLOADING.name,
                        p.bytesTransferred,
                        p.bytesTotal,
                    )
                }
                val text = when (p.stage) {
                    "MERGING" -> "Merging audio and video…"
                    else -> "${activePercent}%${p.etaSeconds?.let { " • ETA ${formatEta(it)}" } ?: ""}"
                }
                postProgressNotification(
                    title ?: "Downloading",
                    text,
                    activePercent,
                    indeterminate = p.bytesTotal == null && p.stage == "DOWNLOADING",
                    status = if (p.stage == "MERGING") DownloadStatus.MERGING else DownloadStatus.DOWNLOADING,
                )
            }
        }

        workerJob = scope.launch {
            val result = engine.download(request) { p ->
                progressChannel.trySend(p)
            }
            progressChannel.close()
            updater.join()
            when (result) {
                is EngineResult.Success -> finalizeItem(item, request, taskId, title, container, kind)
                is EngineResult.Failure -> {
                    storage.cleanupStaging(taskId)
                    handleEngineFailure(item.id, result.error)
                }
            }
        }
        workerJob?.join()
        workerJob = null
    }

    private suspend fun finalizeItem(
        item: DownloadItemEntity,
        request: DownloadRequest,
        taskId: String,
        title: String?,
        container: String,
        kind: FormatKind,
    ) {
        if (timedOut) {
            storage.cleanupStaging(taskId)
            return
        }
        if (pauseRequested) {
            pauseRequested = false
            storage.cleanupStaging(taskId)
            repository.markPaused(item.id)
            return
        }
        repository.updateStatus(item.id, DownloadStatus.SAVING.name)
        postProgressNotification(title ?: "Saving", "Saving to gallery…", 100, indeterminate = true, status = DownloadStatus.SAVING)
        val file = engine.outputFile(request)?.let { File(it) } ?: storage.findStagingFile(taskId, request.videoId, container)
        if (file == null || !file.isFile) {
            storage.cleanupStaging(taskId)
            failItem(item.id, ErrorMapper.fromCode(ErrorMapper.STORAGE_PERMISSION_DENIED, "Staging file missing"))
            return
        }
        val settings = runCatching { settingsStore.settings.first() }.getOrDefault(app.grabyt.data.AppSettings())
        val treeUri = if (request.destination.kind == DestinationKind.SAF_TREE) request.destination.treeUri else null
        when (val stored = storage.finalize(file, title, container, if (kind == FormatKind.VIDEO) "video" else "audio", request.videoId, treeUri)) {
            is MediaStorage.StoreResult.Stored -> {
                repository.markCompleted(item.id, stored.uri, stored.relativePath, stored.sizeBytes)
                storage.cleanupStaging(taskId)
                postProgressNotification(title ?: "Download complete", "Saved", 100, indeterminate = false, status = DownloadStatus.COMPLETED)
            }
            is MediaStorage.StoreResult.Failed -> {
                storage.cleanupStaging(taskId)
                failItem(item.id, ErrorMapper.fromCode(stored.code, stored.message))
            }
        }
    }

    private suspend fun failItemAfter(itemId: Long, taskId: String, error: EngineError) {
        storage.cleanupStaging(taskId)
        failItem(itemId, error)
    }

    private suspend fun failItem(itemId: Long, error: EngineError) {
        hadFailure = true
        val message = ErrorMapper.safeForPersistence(error.message, error.code)
        repository.markFailed(itemId, error.code, message)
        postProgressNotification(
            "Download failed",
            error.userFacingCopy,
            progressPercent = null,
            indeterminate = false,
            ongoing = true,
            status = DownloadStatus.FAILED,
            itemId = itemId,
        )
    }

    private suspend fun handleEngineFailure(itemId: Long, error: EngineError) {
        when {
            pauseRequested -> {
                pauseRequested = false
                repository.markPaused(itemId)
            }
            timedOut -> {
                // onTimeout persists PAUSED + TIMEOUT and owns notification/stopSelf.
            }
            error.code == EngineErrorCodes.CANCELLED_BY_USER -> {
                val current = repository.getById(itemId)
                if (current?.status != DownloadStatus.CANCELLED.name) repository.markCancelled(itemId)
            }
            else -> failItem(itemId, ErrorMapper.fromCode(error.code, error.message))
        }
    }

    private suspend fun cancelItem(itemId: Long) {
        val item = repository.getById(itemId) ?: return
        if (activeItemId == itemId) {
            activeTaskId?.let { taskId ->
                runCatching { engine.cancel(taskId) }
                runCatching { storage.cleanupStaging(taskId) }
            }
            pauseRequested = false
            runCatching { repository.markCancelled(itemId) }
            postProgressNotification("Download cancelled", "Cancelled", null, indeterminate = false, ongoing = false, status = DownloadStatus.CANCELLED)
            return
        }
        val status = runCatching { DownloadStatus.valueOf(item.status) }.getOrDefault(DownloadStatus.QUEUED)
        if (DownloadStateMachine.canCancel(status)) {
            repository.markCancelled(itemId)
            postProgressNotification("Download cancelled", "Cancelled", null, indeterminate = false, ongoing = false, status = DownloadStatus.CANCELLED)
            stopIfIdle()
        }
    }

    private suspend fun pauseItem(itemId: Long) {
        val item = repository.getById(itemId) ?: return
        if (activeItemId == itemId) {
            pauseRequested = true
            activeTaskId?.let { runCatching { engine.cancel(it) } }
            return
        }
        val status = runCatching { DownloadStatus.valueOf(item.status) }.getOrDefault(DownloadStatus.QUEUED)
        if (status == DownloadStatus.QUEUED || DownloadStatus.DOWNLOADING == status) {
            if (DownloadStateMachine.canTransition(status, DownloadStatus.PAUSED)) {
                repository.markPaused(itemId)
                postProgressNotification("Download paused", "Paused", null, indeterminate = false, ongoing = false, status = DownloadStatus.PAUSED)
                stopIfIdle()
            }
        }
    }

    private suspend fun retryItem(itemId: Long) {
        val item = repository.getById(itemId) ?: return
        val status = runCatching { DownloadStatus.valueOf(item.status) }.getOrDefault(DownloadStatus.QUEUED)
        if (status == DownloadStatus.FAILED) {
            repository.retry(itemId)
        } else if (status == DownloadStatus.PAUSED) {
            repository.resume(itemId)
        }
    }

    private suspend fun resumeItem(itemId: Long) {
        val item = repository.getById(itemId) ?: return
        if (item.status == DownloadStatus.PAUSED.name) {
            repository.resume(itemId)
        }
    }

    private suspend fun stopIfIdle() {
        if (activeItemId == null && !workerRunning.get() && repository.nextQueued() == null) {
            finishForeground()
            stopSelf()
        }
    }

    private fun finishForeground() {
        runCatching {
            if (hadFailure) {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
            } else {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            }
        }
        stopSelf()
    }

    private fun networkAllowed(wifiOnly: Boolean): Boolean {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) return false
        if (wifiOnly) {
            return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        }
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
    }

    private fun formatEta(seconds: Long): String {
        val m = seconds / 60
        val s = seconds % 60
        return "%d:%02d".format(m, s)
    }

    private fun promoteToForeground(notification: Notification) {
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
        )
    }

    private fun postProgressNotification(
        title: String,
        text: String,
        progressPercent: Int?,
        indeterminate: Boolean,
        ongoing: Boolean = true,
        status: DownloadStatus = DownloadStatus.DOWNLOADING,
        itemId: Long? = activeItemId,
    ) {
        val manager = notificationManager ?: return
        val notification = buildNotification(
            text = text.ifBlank { title },
            progressPercent = progressPercent,
            ongoing = ongoing && !status.isTerminal,
            indeterminate = indeterminate,
            status = status,
            itemId = itemId,
            showRetry = status == DownloadStatus.FAILED,
            showPause = status == DownloadStatus.DOWNLOADING || status == DownloadStatus.RESOLVING || status == DownloadStatus.MERGING,
            showCancel = !status.isTerminal,
            title = title,
        )
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }

    private fun buildNotification(
        text: String,
        progressPercent: Int?,
        ongoing: Boolean,
        indeterminate: Boolean = false,
        status: DownloadStatus = DownloadStatus.DOWNLOADING,
        itemId: Long? = null,
        showRetry: Boolean = false,
        showPause: Boolean = false,
        showCancel: Boolean = false,
        title: String = "GrabYT",
    ): Notification {
        val safeTitle = ErrorMapper.truncateForNotification(title, 60)
        val safeText = ErrorMapper.truncateForNotification(text, 120)
        val icon = when (status) {
            DownloadStatus.COMPLETED -> android.R.drawable.stat_sys_download_done
            DownloadStatus.FAILED, DownloadStatus.CANCELLED -> android.R.drawable.stat_notify_error
            else -> android.R.drawable.stat_sys_download
        }
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(icon)
            .setContentTitle(safeTitle)
            .setContentText(safeText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(safeText))
            .setContentIntent(contentIntent)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setOngoing(ongoing && !status.isTerminal)
            .setAutoCancel(status == DownloadStatus.COMPLETED)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        if (progressPercent != null || indeterminate) {
            builder.setProgress(100, (progressPercent ?: 0).coerceIn(0, 100), indeterminate)
        }
        if (itemId != null && itemId > 0) {
            if (showPause) {
                builder.addAction(0, "Pause", servicePendingIntent(ACTION_PAUSE, itemId, 1))
            }
            if (showRetry) {
                builder.addAction(0, "Retry", servicePendingIntent(ACTION_RETRY, itemId, 2))
            }
            if (showCancel) {
                builder.addAction(0, "Cancel", servicePendingIntent(ACTION_CANCEL, itemId, 3))
            }
        }
        return builder.build()
    }

    private fun servicePendingIntent(action: String, itemId: Long, requestCode: Int): PendingIntent {
        val intent = Intent(this, DownloadService::class.java)
            .setAction(action)
            .putExtra(EXTRA_ITEM_ID, itemId)
        return PendingIntent.getService(
            this,
            itemId.toInt() * 10 + requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Downloads",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Download progress and completed files"
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                setShowBadge(false)
            }
            notificationManager?.createNotificationChannel(channel)
        }
    }
}
