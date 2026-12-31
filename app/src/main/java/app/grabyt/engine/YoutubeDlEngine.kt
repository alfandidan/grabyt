package app.grabyt.engine

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * The only class in the app allowed to touch youtubedl-android (SPEC §1).
 * Everything it exposes goes through [DownloaderEngine].
 */
class YoutubeDlEngine(
    context: Context,
    private val io: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
) : DownloaderEngine {
    private val appContext = context.applicationContext
    private val initMutex = Mutex()
    private val updateMutex = Mutex()
    private val activeTasks = ConcurrentHashMap<String, Boolean>()

    @Volatile
    private var initialized = false

    @Volatile
    private var ffmpegReady = false

    override suspend fun initialize(): EngineResult<Unit> {
        if (initialized) return EngineResult.Success(Unit)
        return initMutex.withLock {
            if (initialized) return@withLock EngineResult.Success(Unit)
            withContext(io) {
                try {
                    YoutubeDL.getInstance().init(appContext)
                    ffmpegReady = try {
                        FFmpeg.getInstance().init(appContext)
                        true
                    } catch (_: Throwable) {
                        false
                    }
                    initialized = true
                    EngineResult.Success(Unit)
                } catch (t: Throwable) {
                    EngineResult.Failure(
                        EngineErrorCodes.of(
                            EngineErrorCodes.UNKNOWN_ERROR,
                            "Engine init failed: ${t.javaClass.simpleName}",
                        )
                    )
                }
            }
        }
    }

    override suspend fun fetchMetadata(url: String): EngineResult<MediaMetadata> {
        val spec = YtDlpArgumentBuilder.buildMetadata(url)
            ?: return EngineResult.Failure(EngineErrorCodes.of(EngineErrorCodes.INVALID_URL))
        val init = initialize()
        if (init is EngineResult.Failure) return init
        return withContext(io) {
            try {
                val request = YoutubeDLRequest(spec.url)
                for ((flag, value) in spec.options) {
                    if (value == null) request.addOption(flag) else request.addOption(flag, value)
                }
                request.addCommands(spec.extraBeforeUrl)
                val info = YoutubeDL.getInstance().getInfo(request)
                val videoId = url.substringAfter("v=").take(11)
                val formats = ArrayList<FormatChoice>()
                info.formats?.forEach { f ->
                    val height = f.height.takeIf { it > 0 }
                    val hasVideo = f.vcodec != null && f.vcodec != "none" && height != null
                    if (hasVideo && height != null) {
                        val res = when {
                            height >= 1080 -> "1080p"
                            height >= 720 -> "720p"
                            height >= 480 -> "480p"
                            else -> "360p"
                        }
                        formats += FormatChoice(
                            formatId = f.formatId ?: "",
                            kind = FormatKind.VIDEO,
                            container = "mp4",
                            resolution = res,
                            height = height,
                            approxSizeBytes = (if (f.fileSize > 0) f.fileSize else f.fileSizeApproximate).takeIf { it > 0 },
                        )
                    }
                }
                formats += FormatChoice(
                    formatId = "audio_m4a",
                    kind = FormatKind.AUDIO,
                    container = "m4a",
                    bitrateKbps = null,
                )
                formats += FormatChoice(
                    formatId = "audio_mp3",
                    kind = FormatKind.AUDIO,
                    container = "mp3",
                )
                EngineResult.Success(
                    MediaMetadata(
                        videoId = info.id?.takeIf { it.length == 11 } ?: videoId,
                        title = info.title ?: "",
                        durationSeconds = info.duration.toLong().coerceAtLeast(0),
                        thumbnailUrl = info.thumbnail?.takeIf { it.startsWith("https://") },
                        availableFormats = formats.distinctBy { it.formatId },
                    )
                )
            } catch (_: YoutubeDL.CanceledException) {
                EngineResult.Failure(EngineErrorCodes.of(EngineErrorCodes.CANCELLED_BY_USER))
            } catch (_: InterruptedException) {
                EngineResult.Failure(EngineErrorCodes.of(EngineErrorCodes.CANCELLED_BY_USER))
            } catch (t: Throwable) {
                EngineResult.Failure(failureFromThrowable(t))
            }
        }
    }

    override suspend fun download(
        request: DownloadRequest,
        onProgress: (DownloadProgress) -> Unit,
    ): EngineResult<TaskId> {
        val spec = YtDlpArgumentBuilder.buildDownload(request)
            ?: return EngineResult.Failure(EngineErrorCodes.of(EngineErrorCodes.INVALID_URL))
        if (activeTasks.putIfAbsent(request.taskId, true) != null) {
            return EngineResult.Failure(
                EngineErrorCodes.of(EngineErrorCodes.UNKNOWN_ERROR, "Task already running")
            )
        }
        val init = initialize()
        if (init is EngineResult.Failure) {
            activeTasks.remove(request.taskId)
            return init
        }
        if (request.formatChoice.kind == FormatKind.AUDIO &&
            request.formatChoice.container == "mp3" &&
            !ffmpegReady
        ) {
            activeTasks.remove(request.taskId)
            return EngineResult.Failure(
                EngineErrorCodes.of(EngineErrorCodes.FFMPEG_MERGE_ERROR, "FFmpeg not available for MP3 conversion")
            )
        }
        return withContext(io) {
            try {
                val ytRequest = YoutubeDLRequest(spec.url)
                for ((flag, value) in spec.options) {
                    if (value == null) ytRequest.addOption(flag) else ytRequest.addOption(flag, value)
                }
                ytRequest.addCommands(spec.extraBeforeUrl)

                val stageRef = java.util.concurrent.atomic.AtomicReference("DOWNLOADING")
                val totalRef = java.util.concurrent.atomic.AtomicLong(-1L)
                val callback: (Float, Long, String) -> Unit = { progress, eta, line ->
                    val lower = line.lowercase()
                    val stage = when {
                        "[merger]" in lower || "merging formats" in lower || "[extractaudio]" in lower ||
                            "extractaudio" in lower || "fixing" in lower || "adding metadata" in lower ||
                            "embedding thumbnail" in lower || "deleting original file" in lower -> "MERGING"
                        "[download] destination" in lower || "[download]" in lower -> "DOWNLOADING"
                        else -> stageRef.get()
                    }
                    stageRef.set(stage)
                    val parsed = YtDlpProgressParser.parse(line)
                    if (parsed.totalBytes != null) totalRef.set(parsed.totalBytes)
                    val pct = progress.coerceIn(0f, 100f)
                    val total = totalRef.get().takeIf { it > 0 }
                    val status = if (stage == "MERGING") DownloadStatus.MERGING else DownloadStatus.DOWNLOADING
                    runCatching {
                        onProgress(
                            DownloadProgress(
                                taskId = request.taskId,
                                status = status,
                                bytesTransferred = if (total != null) (total * pct / 100.0).toLong() else 0L,
                                bytesTotal = total,
                                speedKbps = parsed.speedKbps,
                                etaSeconds = eta.takeIf { it > 0 } ?: parsed.etaSeconds,
                                stage = stage,
                            )
                        )
                    }
                }

                val response = YoutubeDL.getInstance().execute(ytRequest, request.taskId, callback)
                if (response.exitCode != 0) {
                    val raw = buildString {
                        append(response.err ?: "")
                        append(' ')
                        append(response.out ?: "")
                    }
                    val code = EngineErrorCodes.classifyText(raw)
                    EngineResult.Failure(EngineErrorCodes.of(code, "exit=${response.exitCode}"))
                } else if (outputFile(request) == null) {
                    EngineResult.Failure(
                        EngineErrorCodes.of(EngineErrorCodes.UNKNOWN_ERROR, "Output file missing after download")
                    )
                } else {
                    EngineResult.Success(request.taskId)
                }
            } catch (_: YoutubeDL.CanceledException) {
                EngineResult.Failure(EngineErrorCodes.of(EngineErrorCodes.CANCELLED_BY_USER))
            } catch (_: InterruptedException) {
                EngineResult.Failure(EngineErrorCodes.of(EngineErrorCodes.CANCELLED_BY_USER))
            } catch (t: Throwable) {
                EngineResult.Failure(failureFromThrowable(t))
            } finally {
                activeTasks.remove(request.taskId)
            }
        }
    }

    override suspend fun cancel(taskId: TaskId): EngineResult<Unit> {
        if (activeTasks.remove(taskId) == null) return EngineResult.Success(Unit)
        return withContext(io) {
            try {
                YoutubeDL.getInstance().destroyProcessById(taskId)
                EngineResult.Success(Unit)
            } catch (_: Throwable) {
                EngineResult.Success(Unit)
            }
        }
    }

    override suspend fun updateEngine(channel: String): EngineResult<UpdateResult> {
        if (channel != "stable") {
            return EngineResult.Failure(
                EngineErrorCodes.of(EngineErrorCodes.UPDATE_FAILED, "Unsupported update channel")
            )
        }
        val init = initialize()
        if (init is EngineResult.Failure) {
            return EngineResult.Failure(EngineErrorCodes.of(EngineErrorCodes.UPDATE_FAILED, "Engine not initialized"))
        }
        return updateMutex.withLock {
            if (activeTasks.isNotEmpty()) {
                return@withLock EngineResult.Failure(
                    EngineErrorCodes.of(EngineErrorCodes.UPDATE_FAILED, "Downloads are active")
                )
            }
            withContext(io) {
                val previous = runCatching { YoutubeDL.getInstance().versionName(appContext) }.getOrNull()
                try {
                    // Fixed official source only; updater always talks HTTPS to GitHub releases.
                    YoutubeDL.getInstance().updateYoutubeDL(appContext, YoutubeDL.UpdateChannel.STABLE)
                    val updated = runCatching { YoutubeDL.getInstance().versionName(appContext) }.getOrNull()
                    EngineResult.Success(
                        UpdateResult(
                            channel = channel,
                            previousVersion = previous,
                            newVersion = updated,
                            success = true,
                        )
                    )
                } catch (t: Throwable) {
                    EngineResult.Failure(
                        EngineErrorCodes.of(EngineErrorCodes.UPDATE_FAILED, "Update failed: ${t.javaClass.simpleName}")
                    )
                }
            }
        }
    }

    override suspend fun engineVersion(): String? = runCatching {
        if (!initialized) initialize()
        YoutubeDL.getInstance().versionName(appContext)
            ?: YoutubeDL.getInstance().version(appContext)
    }.getOrNull()

    override fun outputFile(request: DownloadRequest): String? {
        val id = request.videoId.takeIf { Regex("^[A-Za-z0-9_-]{11}$").matches(it) } ?: return null
        val dir = File(request.stagingDirPath)
        val expected = File(dir, "grabyt_$id.${request.formatChoice.container}")
        if (expected.isFile && expected.length() > 0) return expected.absolutePath
        val candidates = dir.listFiles { f ->
            f.isFile && f.name.startsWith("grabyt_$id.") &&
                f.name.substringAfterLast('.', "") in setOf("mp4", "m4a", "mp3")
        } ?: return null
        return candidates.maxByOrNull { it.length() }?.absolutePath
    }

    private fun failureFromThrowable(t: Throwable): EngineError {
        if (t is YoutubeDL.CanceledException || t is InterruptedException) {
            return EngineErrorCodes.of(EngineErrorCodes.CANCELLED_BY_USER)
        }
        val raw = (t.message ?: "") + " " + (t.cause?.message ?: "")
        val code = when {
            t is YoutubeDLException && "Unable to parse video information" in raw -> EngineErrorCodes.UNKNOWN_ERROR
            else -> EngineErrorCodes.classifyText(raw)
        }
        return EngineErrorCodes.of(code, t.javaClass.simpleName)
    }
}
