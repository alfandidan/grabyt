package app.grabyt.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadItemDao {
    @Query("SELECT * FROM download_items ORDER BY created_at DESC, id DESC")
    fun observeAll(): Flow<List<DownloadItemEntity>>

    @Query("SELECT * FROM download_items WHERE item_type = :itemType ORDER BY created_at DESC, id DESC")
    fun observeByType(itemType: String): Flow<List<DownloadItemEntity>>

    @Query("SELECT * FROM download_items WHERE id = :id")
    fun observeById(id: Long): Flow<DownloadItemEntity?>

    @Query("SELECT * FROM download_items WHERE id = :id")
    suspend fun getById(id: Long): DownloadItemEntity?

    @Insert
    suspend fun insert(entity: DownloadItemEntity): Long

    @Update
    suspend fun update(entity: DownloadItemEntity)

    @Query(
        "SELECT * FROM download_items WHERE item_type = 'download' AND status = 'QUEUED' " +
            "ORDER BY created_at ASC, id ASC LIMIT 1"
    )
    suspend fun nextQueued(): DownloadItemEntity?

    @Query("SELECT * FROM download_items WHERE status = :status ORDER BY created_at ASC, id ASC")
    suspend fun byStatus(status: String): List<DownloadItemEntity>

    @Query(
        "SELECT * FROM download_items WHERE item_type = 'download' AND status NOT IN ('COMPLETED','CANCELLED') " +
            "ORDER BY created_at ASC, id ASC"
    )
    suspend fun unfinishedDownloads(): List<DownloadItemEntity>

    @Query(
        "SELECT COUNT(*) FROM download_items WHERE item_type = 'download' AND status NOT IN ('COMPLETED','FAILED','CANCELLED')"
    )
    suspend fun countInQueue(): Int

    @Query(
        "SELECT * FROM download_items WHERE item_type = 'download' AND normalized_url = :normalizedUrl " +
            "AND status IN ('QUEUED','RESOLVING','DOWNLOADING','MERGING','SAVING','PAUSED') " +
            "ORDER BY created_at ASC LIMIT 1"
    )
    suspend fun findInQueueByUrl(normalizedUrl: String): DownloadItemEntity?

    @Query("UPDATE download_items SET status = :status, updated_at = :now WHERE id = :id")
    suspend fun updateStatus(id: Long, status: String, now: Long)

    @Query("UPDATE download_items SET status = :status, updated_at = :now WHERE status IN (:fromStatuses)")
    suspend fun recoverInterrupted(fromStatuses: List<String>, status: String, now: Long): Int

    @Query(
        "UPDATE download_items SET status = :status, bytes_transferred = :bytes, bytes_total = :total, " +
            "updated_at = :now WHERE id = :id"
    )
    suspend fun updateProgress(id: Long, status: String, bytes: Long, total: Long?, now: Long)

    @Query(
        "UPDATE download_items SET status = 'COMPLETED', output_uri = :outputUri, " +
            "output_relative_path = :relativePath, size_bytes = :sizeBytes, bytes_transferred = :sizeBytes, " +
            "bytes_total = :sizeBytes, error_code = NULL, error_message = NULL, updated_at = :now, " +
            "completed_at = :now WHERE id = :id"
    )
    suspend fun markCompleted(id: Long, outputUri: String, relativePath: String?, sizeBytes: Long, now: Long)

    @Query(
        "UPDATE download_items SET status = :status, error_code = :errorCode, error_message = :errorMessage, " +
            "updated_at = :now WHERE id = :id"
    )
    suspend fun markStopped(id: Long, status: String, errorCode: String?, errorMessage: String?, now: Long)

    @Query(
        "UPDATE download_items SET status = 'QUEUED', error_code = NULL, error_message = NULL, " +
            "bytes_transferred = 0, bytes_total = NULL, updated_at = :now WHERE id = :id"
    )
    suspend fun markQueued(id: Long, now: Long)

    @Query(
        "UPDATE download_items SET status = 'QUEUED', error_code = NULL, error_message = NULL, " +
            "bytes_transferred = 0, bytes_total = NULL, retry_count = retry_count + 1, updated_at = :now WHERE id = :id"
    )
    suspend fun retry(id: Long, now: Long)

    @Query("UPDATE download_items SET title = :title, duration_seconds = :durationSeconds, updated_at = :now WHERE id = :id")
    suspend fun updateMetadata(id: Long, title: String?, durationSeconds: Long?, now: Long)

    @Query("UPDATE download_items SET output_uri = NULL, output_relative_path = NULL, size_bytes = NULL, completed_at = NULL WHERE id = :id")
    suspend fun clearOutput(id: Long)

    @Query("DELETE FROM download_items WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM download_items WHERE item_type = 'history'")
    suspend fun deleteAllHistory()

    @Query("DELETE FROM download_items")
    suspend fun deleteAll()
}
