package app.grabyt.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Values stored in the `item_type` column. */
object DownloadItemTypes {
    const val DOWNLOAD = "download"
    const val HISTORY = "history"
}

/** Values stored in the `format_kind` column. */
object FormatKindValues {
    const val VIDEO = "video"
    const val AUDIO = "audio"
}

/** Values stored in the `source` column. */
object DownloadSources {
    const val SHARE = "share"
    const val PASTE = "paste"
    const val CLIPBOARD = "clipboard"
}

/**
 * Single unified table `download_items` (SPEC §5). Never contains signed stream URLs,
 * tokens or cookies: only the public YouTube URL, metadata, status and output URI/path.
 */
@Entity(
    tableName = "download_items",
    indices = [
        Index(value = ["status"], name = "idx_download_items_status"),
        Index(value = ["created_at"], name = "idx_download_items_created"),
        Index(value = ["normalized_url"], name = "idx_download_items_url"),
    ],
)
data class DownloadItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "item_type") val itemType: String = DownloadItemTypes.DOWNLOAD,
    @ColumnInfo(name = "original_url") val originalUrl: String,
    @ColumnInfo(name = "normalized_url") val normalizedUrl: String,
    @ColumnInfo(name = "video_id") val videoId: String? = null,
    val title: String? = null,
    @ColumnInfo(name = "duration_seconds") val durationSeconds: Long? = null,
    @ColumnInfo(name = "format_kind") val formatKind: String,
    val resolution: String? = null,
    val container: String? = null,
    val status: String,
    @ColumnInfo(name = "bytes_transferred", defaultValue = "0") val bytesTransferred: Long = 0,
    @ColumnInfo(name = "bytes_total") val bytesTotal: Long? = null,
    @ColumnInfo(name = "output_uri") val outputUri: String? = null,
    @ColumnInfo(name = "output_relative_path") val outputRelativePath: String? = null,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long? = null,
    @ColumnInfo(name = "error_code") val errorCode: String? = null,
    @ColumnInfo(name = "error_message") val errorMessage: String? = null,
    @ColumnInfo(name = "retry_count", defaultValue = "0") val retryCount: Int = 0,
    @ColumnInfo(name = "auto_download", defaultValue = "0") val autoDownload: Boolean = false,
    @ColumnInfo(name = "wifi_only", defaultValue = "0") val wifiOnly: Boolean = false,
    val source: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "completed_at") val completedAt: Long? = null,
) {
    val isActiveOrQueued: Boolean
        get() = status == "QUEUED" || status == "RESOLVING" || status == "DOWNLOADING" ||
            status == "MERGING" || status == "SAVING" || status == "PAUSED"
}

/**
 * Pure factory for new rows. It only accepts already-validated fields; there is no
 * parameter for raw engine output, headers or signed URLs, so those cannot be persisted.
 */
object DownloadItemFactory {
    fun newQueued(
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
        now: Long,
        itemType: String = DownloadItemTypes.DOWNLOAD,
    ): DownloadItemEntity = DownloadItemEntity(
        itemType = itemType,
        originalUrl = originalUrl,
        normalizedUrl = normalizedUrl,
        videoId = videoId,
        title = title,
        durationSeconds = durationSeconds,
        formatKind = if (formatKind == FormatKindValues.AUDIO) FormatKindValues.AUDIO else FormatKindValues.VIDEO,
        resolution = resolution,
        container = container,
        status = "QUEUED",
        bytesTransferred = 0,
        bytesTotal = null,
        retryCount = 0,
        autoDownload = autoDownload,
        wifiOnly = wifiOnly,
        source = source,
        createdAt = now,
        updatedAt = now,
    )
}
