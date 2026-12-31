package app.grabyt.storage

import android.content.ClipData
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import app.grabyt.core.FilenameSanitizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Staging + final export to MediaStore (`IS_PENDING` flow) or a user-chosen SAF tree,
 * plus read-only content:// intents for Open/Share (SPEC §6, SECURITY §2/§4).
 */
class MediaStorage(private val context: Context) {
    private val resolver get() = context.contentResolver

    sealed class StoreResult {
        data class Stored(
            val uri: String,
            val relativePath: String,
            val displayName: String,
            val sizeBytes: Long,
        ) : StoreResult()

        data class Failed(val code: String, val message: String) : StoreResult()
    }

    private val stagingRoot: File
        get() = File(context.cacheDir, STAGING_DIR_NAME)

    fun stagingRootDir(): File = stagingRoot

    /** Creates (if needed) `<cacheDir>/GrabYT-staging/<taskId>/` and verifies containment. */
    fun stagingDir(taskId: String): File {
        require(TASK_ID.matches(taskId)) { "Invalid task id" }
        val root = stagingRoot.canonicalFile
        val dir = File(root, taskId).canonicalFile
        require(isDirectChild(root, dir)) { "Staging path escape" }
        if (!dir.exists() && !dir.mkdirs()) throw IOException("Cannot create staging directory")
        return dir
    }

    /** Returns an existing staging dir only; never creates one. */
    fun existingStagingDir(taskId: String): File? {
        if (!TASK_ID.matches(taskId)) return null
        return try {
            val root = stagingRoot.canonicalFile
            val dir = File(root, taskId).canonicalFile
            if (isDirectChild(root, dir) && dir.isDirectory) dir else null
        } catch (_: IOException) {
            null
        }
    }

    private fun isDirectChild(root: File, child: File): Boolean =
        child.parentFile?.canonicalPath == root.canonicalPath

    /** True when [file] resolves directly inside the canonical staging root. */
    fun isInsideStaging(file: File): Boolean {
        return try {
            val root = stagingRoot.canonicalFile
            val canonical = file.canonicalFile
            canonical.path.startsWith(root.path + File.separator)
        } catch (_: IOException) {
            false
        }
    }

    /** Deletes one task's staging directory. Refuses anything outside the staging root. */
    fun cleanupStaging(taskId: String): Boolean {
        val dir = existingStagingDir(taskId) ?: return false
        if (!isInsideStaging(dir)) return false
        return dir.deleteRecursively()
    }

    /** Removes every staging entry; call only when no download is running (service start). */
    fun cleanupAllStaging(): Int {
        val root = stagingRoot
        val children = root.listFiles() ?: return 0
        var removed = 0
        for (child in children) {
            val canonical = try {
                child.canonicalFile
            } catch (_: IOException) {
                continue
            }
            if (!canonical.path.startsWith(root.canonicalFile.path + File.separator)) continue
            if (canonical.deleteRecursively()) removed++
        }
        return removed
    }

    /** Housekeeping: remove staging entries older than [maxAgeMs] (default 7 days). */
    fun sweepOrphans(maxAgeMs: Long = DEFAULT_ORPHAN_AGE_MS, now: Long = System.currentTimeMillis()): Int {
        val root = stagingRoot
        val children = root.listFiles() ?: return 0
        var removed = 0
        for (child in children) {
            val canonical = try {
                child.canonicalFile
            } catch (_: IOException) {
                continue
            }
            if (!canonical.path.startsWith(root.canonicalFile.path + File.separator)) continue
            if (now - canonical.lastModified() > maxAgeMs && canonical.deleteRecursively()) removed++
        }
        return removed
    }

    /** Locate a completed staging file (fixed internal name, bounded media extension). */
    fun findStagingFile(taskId: String, videoId: String, container: String): File? {
        val dir = existingStagingDir(taskId) ?: return null
        val id = videoId.takeIf { Regex("^[A-Za-z0-9_-]{11}$").matches(it) } ?: return null
        val expected = File(dir, "grabyt_$id.${container.takeIf { it in ALLOWED_CONTAINERS } ?: "mp4"}")
        if (expected.isFile && expected.length() > 0 && isInsideStaging(expected)) return expected
        val files = dir.listFiles { f ->
            f.isFile && f.name.startsWith("grabyt_$id.") &&
                f.name.substringAfterLast('.', "") in ALLOWED_CONTAINERS
        } ?: return null
        return files.filter { isInsideStaging(it) && it.length() > 0 }.maxByOrNull { it.length() }
    }

    /**
     * Atomically publishes [sourceFile] to MediaStore or SAF. Copies into a pending row,
     * then clears IS_PENDING only after the copy succeeds.
     */
    suspend fun finalize(
        sourceFile: File,
        title: String?,
        container: String,
        formatKind: String,
        videoId: String,
        treeUri: String? = null,
    ): StoreResult = withContext(Dispatchers.IO) {
        val ext = if (container in ALLOWED_CONTAINERS) container else return@withContext StoreResult.Failed(
            "STORAGE_PERMISSION_DENIED", "Unsupported container"
        )
        if (!sourceFile.isFile || sourceFile.length() <= 0 || !isInsideStaging(sourceFile)) {
            return@withContext StoreResult.Failed("STORAGE_PERMISSION_DENIED", "Staging file missing")
        }
        try {
            if (!treeUri.isNullOrBlank()) {
                saveToSaf(sourceFile, title, ext, videoId, treeUri)
            } else {
                saveToMediaStore(sourceFile, title, ext, formatKind, videoId)
            }
        } catch (e: SecurityException) {
            StoreResult.Failed("STORAGE_PERMISSION_DENIED", "Storage permission denied")
        } catch (e: IOException) {
            val diskFull = (e.message ?: "").lowercase().contains("no space")
            if (diskFull) StoreResult.Failed("DISK_FULL", "Storage full") else StoreResult.Failed(
                "STORAGE_PERMISSION_DENIED", "Could not write file"
            )
        } catch (e: Exception) {
            StoreResult.Failed("STORAGE_PERMISSION_DENIED", "Could not write file")
        }
    }

    private fun saveToMediaStore(
        sourceFile: File,
        title: String?,
        ext: String,
        formatKind: String,
        videoId: String,
    ): StoreResult {
        val isVideo = formatKind == "video" && ext == "mp4"
        val collection = if (isVideo) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val folder = if (isVideo) {
            Environment.DIRECTORY_MOVIES + "/GrabYT"
        } else {
            Environment.DIRECTORY_MUSIC + "/GrabYT"
        }
        val relativePath = "$folder/"
        val mime = mimeFor(ext)
        val displayName = FilenameSanitizer.uniqueDisplayName(title, ext, videoId) { candidate ->
            existsInMediaStore(collection, relativePath, candidate)
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri: Uri = resolver.insert(collection, values)
            ?: return StoreResult.Failed("STORAGE_PERMISSION_DENIED", "MediaStore insert failed")
        try {
            val out = resolver.openOutputStream(uri, "w")
                ?: throw IOException("Cannot open MediaStore output")
            out.use { os -> sourceFile.inputStream().use { it.copyTo(os) } }
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            val updated = resolver.update(uri, done, null, null)
            if (updated <= 0) throw IOException("Could not publish MediaStore row")
            return StoreResult.Stored(
                uri = uri.toString(),
                relativePath = folder + "/" + displayName,
                displayName = displayName,
                sizeBytes = sourceFile.length(),
            )
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
    }

    private fun existsInMediaStore(collection: Uri, relativePath: String, displayName: String): Boolean {
        val projection = arrayOf(MediaStore.MediaColumns._ID)
        val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} = ?"
        runCatching {
            resolver.query(collection, projection, selection, arrayOf(relativePath, displayName), null)?.use { c ->
                if (c.moveToFirst()) return true
            }
        }
        return false
    }

    private fun saveToSaf(
        sourceFile: File,
        title: String?,
        ext: String,
        videoId: String,
        treeUri: String,
    ): StoreResult {
        val tree = Uri.parse(treeUri)
        if (tree.scheme != "content") return StoreResult.Failed("STORAGE_PERMISSION_DENIED", "Invalid folder")
        val parent = DocumentFile.fromTreeUri(context, tree)
            ?: return StoreResult.Failed("STORAGE_PERMISSION_DENIED", "Folder unavailable")
        if (!parent.canWrite()) return StoreResult.Failed("STORAGE_PERMISSION_DENIED", "Folder is not writable")
        val mime = mimeFor(ext)
        val displayName = FilenameSanitizer.uniqueDisplayName(title, ext, videoId) { candidate ->
            parent.findFile(candidate) != null
        }
        val doc = parent.createFile(mime, displayName)
            ?: return StoreResult.Failed("STORAGE_PERMISSION_DENIED", "Could not create file in folder")
        try {
            val out = resolver.openOutputStream(doc.uri, "w")
                ?: throw IOException("Cannot open SAF output")
            out.use { os -> sourceFile.inputStream().use { it.copyTo(os) } }
            val actualName = doc.name?.takeIf { it.isNotBlank() } ?: displayName
            return StoreResult.Stored(
                uri = doc.uri.toString(),
                relativePath = actualName,
                displayName = actualName,
                sizeBytes = sourceFile.length(),
            )
        } catch (e: Exception) {
            runCatching { doc.delete() }
            throw e
        }
    }

    /** Keep the read/write grant for the chosen tree only (SEC-SHARE-5). */
    fun persistTreePermission(treeUri: String?): Boolean {
        val uri = treeUri?.let { Uri.parse(it) } ?: return false
        if (uri.scheme != "content") return false
        return runCatching {
            resolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
            true
        }.getOrDefault(false)
    }

    /** Release persisted grants that are not the currently selected tree. */
    fun releaseOtherTreePermissions(keepTreeUri: String?) {
        val keep = keepTreeUri?.let { Uri.parse(it) }
        for (perm in resolver.persistedUriPermissions) {
            if (perm.uri != keep) {
                runCatching {
                    resolver.releasePersistableUriPermission(
                        perm.uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                    )
                }
            }
        }
    }

    private fun allowedAuthorities(): Set<String> {
        val out = mutableSetOf(MediaStore.AUTHORITY)
        for (perm in resolver.persistedUriPermissions) {
            perm.uri.authority?.let { out += it }
        }
        return out
    }

    /** Delete a file we previously exported; refuses unexpected schemes/authorities. */
    fun deleteOutput(uriString: String?, treeUri: String? = null): Boolean {
        val uri = uriString?.let { runCatching { Uri.parse(it) }.getOrNull() } ?: return false
        if (uri.scheme != "content") return false
        val authority = uri.authority ?: return false
        val allowed = allowedAuthorities().toMutableSet()
        treeUri?.let { runCatching { Uri.parse(it).authority }.getOrNull() }?.let { allowed += it }
        if (authority !in allowed) return false
        return runCatching { resolver.delete(uri, null, null) > 0 }.getOrDefault(false)
    }

    /** Validate that a stored URI is a readable content:// document from an expected authority. */
    fun isReadableContentUri(uriString: String?): Boolean {
        val uri = uriString?.let { runCatching { Uri.parse(it) }.getOrNull() } ?: return false
        if (uri.scheme != "content") return false
        val authority = uri.authority ?: return false
        if (authority !in allowedAuthorities()) return false
        return runCatching {
            resolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
        }.getOrDefault(false)
    }

    /** ACTION_VIEW chooser with a read-only grant; null when the URI is stale/untrusted. */
    fun buildOpenIntent(uriString: String?, container: String?): Intent? {
        if (!isReadableContentUri(uriString)) return null
        val uri = Uri.parse(uriString)
        val mime = mimeFor(container ?: "mp4")
        val view = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newUri(resolver, "GrabYT media", uri)
        }
        return Intent.createChooser(view, "Open with").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /** ACTION_SEND chooser with a read-only grant for the single completed file. */
    fun buildShareIntent(uriString: String?, container: String?, title: String? = null): Intent? {
        if (!isReadableContentUri(uriString)) return null
        val uri = Uri.parse(uriString)
        val mime = mimeFor(container ?: "mp4")
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            if (!title.isNullOrBlank()) putExtra(Intent.EXTRA_TITLE, app.grabyt.core.ErrorMapper.truncateForNotification(title, 120))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newUri(resolver, "GrabYT media", uri)
        }
        return Intent.createChooser(send, "Share with").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    companion object {
        const val STAGING_DIR_NAME = "GrabYT-staging"
        const val DEFAULT_ORPHAN_AGE_MS = 7L * 24 * 60 * 60 * 1000
        private val TASK_ID = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
        private val ALLOWED_CONTAINERS = setOf("mp4", "m4a", "mp3")

        fun mimeFor(container: String?): String = when (container?.lowercase()) {
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            else -> "video/mp4"
        }
    }
}
