package app.grabyt.data

import kotlinx.coroutines.flow.Flow

/**
 * Room-backed queue/repository. The service owns state transitions; callers use
 * these methods to enqueue, observe progress and record outcomes.
 */
class DownloadRepository(
    private val dao: DownloadItemDao,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    companion object {
        /** Cap on non-terminal download rows so a hostile app cannot flood storage. */
        const val MAX_QUEUE_SIZE = 50
    }

    fun observeAll(): Flow<List<DownloadItemEntity>> = dao.observeAll()
    fun observeDownloads(): Flow<List<DownloadItemEntity>> = dao.observeByType(DownloadItemTypes.DOWNLOAD)
    fun observeHistory(): Flow<List<DownloadItemEntity>> = dao.observeByType(DownloadItemTypes.HISTORY)
    fun observeItem(id: Long): Flow<DownloadItemEntity?> = dao.observeById(id)

    suspend fun getById(id: Long): DownloadItemEntity? = dao.getById(id)

    suspend fun pendingCount(): Int = dao.countInQueue()

    suspend fun findInQueueByUrl(normalizedUrl: String): DownloadItemEntity? = dao.findInQueueByUrl(normalizedUrl)

    suspend fun nextQueued(): DownloadItemEntity? = dao.nextQueued()

    suspend fun unfinishedDownloads(): List<DownloadItemEntity> = dao.unfinishedDownloads()

    /**
     * Inserts a new QUEUED download row. Returns the new id, an existing in-queue id
     * when the same normalized URL is already waiting/active, or -1 when the queue cap
     * is reached. Only validated, redacted fields are accepted.
     */
    suspend fun enqueue(
        originalUrl: String,
        normalizedUrl: String,
        videoId: String?,
        title: String?,
        durationSeconds: Long?,
        formatKind: String,
        resolution: String?,
        container: String?,
        source: String,
        autoDownload: Boolean,
        wifiOnly: Boolean,
    ): Long {
        dao.findInQueueByUrl(normalizedUrl)?.let { return it.id }
        if (dao.countInQueue() >= MAX_QUEUE_SIZE) return -1L
        val now = clock()
        return dao.insert(
            DownloadItemFactory.newQueued(
                originalUrl = originalUrl,
                normalizedUrl = normalizedUrl,
                videoId = videoId,
                title = title,
                durationSeconds = durationSeconds,
                formatKind = formatKind,
                resolution = resolution,
                container = container,
                source = source,
                autoDownload = autoDownload,
                wifiOnly = wifiOnly,
                now = now,
            )
        )
    }

    /** Copies a history row into a fresh QUEUED download row. */
    suspend fun redownload(historyId: Long): Long {
        val src = dao.getById(historyId) ?: return -1L
        return enqueue(
            originalUrl = src.originalUrl,
            normalizedUrl = src.normalizedUrl,
            videoId = src.videoId,
            title = src.title,
            durationSeconds = src.durationSeconds,
            formatKind = src.formatKind,
            resolution = src.resolution,
            container = src.container,
            source = src.source,
            autoDownload = src.autoDownload,
            wifiOnly = src.wifiOnly,
        )
    }

    suspend fun updateStatus(id: Long, status: String) = dao.updateStatus(id, status, clock())

    suspend fun updateProgress(id: Long, status: String, bytesTransferred: Long, bytesTotal: Long?) =
        dao.updateProgress(id, status, bytesTransferred.coerceAtLeast(0), bytesTotal?.takeIf { it > 0 }, clock())

    suspend fun updateMetadata(id: Long, title: String?, durationSeconds: Long?) =
        dao.updateMetadata(id, title, durationSeconds, clock())

    suspend fun markCompleted(id: Long, outputUri: String, relativePath: String?, sizeBytes: Long) =
        dao.markCompleted(id, outputUri, relativePath, sizeBytes, clock())

    suspend fun markFailed(id: Long, errorCode: String, errorMessage: String) =
        dao.markStopped(id, "FAILED", errorCode, errorMessage, clock())

    suspend fun markPaused(id: Long, errorCode: String? = null, errorMessage: String? = null) =
        dao.markStopped(id, "PAUSED", errorCode, errorMessage, clock())

    suspend fun markCancelled(id: Long) =
        dao.markStopped(id, "CANCELLED", null, null, clock())

    /** FAILED -> QUEUED (user retry), increments retry_count and clears the error. */
    suspend fun retry(id: Long) = dao.retry(id, clock())

    /** PAUSED -> QUEUED (user resume); does not increment retry_count. */
    suspend fun resume(id: Long) = dao.markQueued(id, clock())

    /** Process-death recovery: in-flight rows go back to QUEUED. Returns rows changed. */
    suspend fun recoverInterrupted(): Int =
        dao.recoverInterrupted(
            listOf("RESOLVING", "DOWNLOADING", "MERGING", "SAVING"),
            "QUEUED",
            clock(),
        )

    suspend fun clearOutput(id: Long) = dao.clearOutput(id)

    suspend fun delete(id: Long) = dao.deleteById(id)

    suspend fun deleteAllHistory() = dao.deleteAllHistory()
}
