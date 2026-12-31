package app.grabyt

import app.grabyt.core.FormatSelector
import app.grabyt.engine.Destination
import app.grabyt.engine.DestinationKind
import app.grabyt.engine.DownloadProgress
import app.grabyt.engine.DownloadRequest
import app.grabyt.engine.DownloaderEngine
import app.grabyt.engine.EngineResult
import app.grabyt.engine.FormatKind
import app.grabyt.engine.MediaMetadata
import app.grabyt.engine.TaskId
import app.grabyt.engine.UpdateResult
import app.grabyt.engine.YtDlpArgumentBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineArgumentSafetyTest {
    private val id = "dQw4w9WgXcQ"
    private val canonical = "https://www.youtube.com/watch?v=$id"

    /** Fake engine that captures exactly what the service would hand to the real engine. */
    private class FakeEngine : DownloaderEngine {
        val requests = mutableListOf<DownloadRequest>()
        override suspend fun initialize(): EngineResult<Unit> = EngineResult.Success(Unit)
        override suspend fun fetchMetadata(url: String): EngineResult<MediaMetadata> =
            EngineResult.Success(MediaMetadata(videoId = url.substringAfter("v="), title = "t", durationSeconds = 1, thumbnailUrl = null))
        override suspend fun download(request: DownloadRequest, onProgress: (DownloadProgress) -> Unit): EngineResult<TaskId> {
            requests += request
            return EngineResult.Success(request.taskId)
        }
        override suspend fun cancel(taskId: TaskId): EngineResult<Unit> = EngineResult.Success(Unit)
        override suspend fun updateEngine(channel: String): EngineResult<UpdateResult> =
            EngineResult.Success(UpdateResult(channel, null, null, true))
        override suspend fun engineVersion(): String? = "test"
        override fun outputFile(request: DownloadRequest): String? = null
    }

    private fun request(
        url: String = canonical,
        videoId: String = id,
        title: String = "Normal title",
        container: String = "mp4",
        kind: FormatKind = FormatKind.VIDEO,
        selector: String = FormatSelector.forChoice(FormatSelector.videoChoice("720p")).selector,
        sort: String? = "vcodec:h264,acodec:m4a,ext:mp4:m4a",
        audioFormat: String? = null,
    ): DownloadRequest {
        val cap = if (kind == FormatKind.VIDEO) FormatSelector.videoChoice("720p") else null
        return DownloadRequest(
            taskId = "t1",
            url = url,
            videoId = videoId,
            title = title,
            formatChoice = app.grabyt.engine.FormatChoice(
                formatId = cap?.formatId ?: "audio",
                kind = kind,
                container = container,
                resolution = cap?.resolution,
                height = cap?.height,
            ),
            selector = selector,
            sort = sort,
            audioFormat = audioFormat,
            destination = Destination(DestinationKind.MEDIA_STORE, relativeFolder = "Movies/GrabYT"),
            stagingDirPath = "/data/user/0/app.grabyt/cache/GrabYT-staging/task-uuid",
        )
    }

    @Test
    fun argvHasFixedOptionsTerminatorAndSingleCanonicalUrlLast() {
        val req = request()
        val spec = YtDlpArgumentBuilder.buildDownload(req)
        assertNotNull(spec)
        val argv = spec!!.toArgv()
        for (flag in listOf("--ignore-config", "--no-playlist", "--no-mtime", "--no-cache-dir", "--newline")) {
            assertTrue("missing $flag", flag in argv)
        }
        // Option terminator is immediately before the URL, and the URL is the final argument.
        assertEquals("--", argv[argv.lastIndex - 1])
        assertEquals(canonical, argv.last())
        assertEquals(1, argv.count { it == canonical })
        assertEquals(1, argv.count { it == "--" })
        // Fixed selector is passed as a single value after -f, never split into extra args.
        val fIndex = argv.indexOf("-f")
        assertTrue(fIndex >= 0)
        assertEquals(FormatSelector.videoSelector(720), argv[fIndex + 1])
        // Output template uses staging dir + fixed id-only name.
        val oIndex = argv.indexOf("-o")
        assertTrue(argv[oIndex + 1].startsWith(req.stagingDirPath + "/grabyt_$id."))
        assertTrue(argv[oIndex + 1].endsWith(".%(ext)s"))
    }

    @Test
    fun audioArgvUsesFixedTranscodeFlagsBeforeTerminator() {
        val sel = FormatSelector.forChoice(FormatSelector.audioChoice("mp3"))
        val req = request(
            container = "mp3", kind = FormatKind.AUDIO, selector = sel.selector, sort = null, audioFormat = sel.audioFormat,
        )
        val argv = YtDlpArgumentBuilder.buildDownload(req)!!.toArgv()
        assertTrue("-x" in argv)
        val ai = argv.indexOf("--audio-format")
        assertEquals("mp3", argv[ai + 1])
        assertEquals("--", argv[argv.lastIndex - 1])
        assertTrue(argv.last().endsWith("v=$id"))
    }

    @Test
    fun titlesCannotInjectOptionsOrPathsIntoArgv() {
        val evilTitle = "--exec=rm -rf / ; $(reboot) ../../etc/passwd"
        val argv = YtDlpArgumentBuilder.buildDownload(request(title = evilTitle))!!.toArgv()
        assertFalse(argv.any { it.contains("--exec") || it.contains("rm -rf") || it.contains("reboot") || it.contains("passwd") })
        assertTrue(argv.last() == canonical)
        // Only fixed options may begin with "-" before the terminator.
        val beforeTerminator = argv.subList(0, argv.indexOf("--"))
        assertTrue(beforeTerminator.all { !it.contains("rm") && !it.contains("exec") })
    }

    @Test
    fun optionLookingOrMalformedUrlsAreRejectedBeforeEngine() {
        assertNull(YtDlpArgumentBuilder.buildDownload(request(url = "--exec=id", videoId = "x")))
        assertNull(YtDlpArgumentBuilder.buildDownload(request(url = "-https://www.youtube.com/watch?v=$id")))
        assertNull(YtDlpArgumentBuilder.buildDownload(request(url = "http://www.youtube.com/watch?v=$id")))
        assertNull(YtDlpArgumentBuilder.buildDownload(request(url = "$canonical&list=PL1")))
        assertNull(YtDlpArgumentBuilder.buildDownload(request(url = "$canonical\n--exec=id")))
        assertNull(YtDlpArgumentBuilder.buildDownload(request(url = "https://youtu.be/$id")))
        assertNull(YtDlpArgumentBuilder.buildDownload(request(url = canonical, videoId = "aaaaaaaaaaa")))
        assertNull(YtDlpArgumentBuilder.buildMetadata("https://youtu.be/$id"))
        assertNull(YtDlpArgumentBuilder.buildMetadata("javascript:alert(1)"))
        assertNull(YtDlpArgumentBuilder.buildMetadata(canonical + "&si=abc"))
        assertNotNull(YtDlpArgumentBuilder.buildMetadata(canonical))
    }

    @Test
    fun metadataArgvAlsoUsesTerminatorAndCanonicalUrlLast() {
        val argv = YtDlpArgumentBuilder.buildMetadata(canonical)!!.toArgv()
        assertEquals("--", argv[argv.lastIndex - 1])
        assertEquals(canonical, argv.last())
        assertEquals(1, argv.count { it == canonical })
    }

    @Test
    fun selectorAndContainerComeFromStrictAllowlists() {
        assertNull(YtDlpArgumentBuilder.buildDownload(request(selector = "best; rm -rf /")))
        assertNull(YtDlpArgumentBuilder.buildDownload(request(selector = "bv*+ba --exec id")))
        assertNull(YtDlpArgumentBuilder.buildDownload(request(sort = "vcodec:h264; rm")))
        assertNull(YtDlpArgumentBuilder.buildDownload(request(container = "exe")))
        assertNull(YtDlpArgumentBuilder.buildDownload(request(container = "mp3", kind = FormatKind.AUDIO, audioFormat = "mp3")))
        assertNull(YtDlpArgumentBuilder.buildDownload(request(container = "mp4", audioFormat = "mp3")))
        assertNull(YtDlpArgumentBuilder.buildDownload(request(container = "mp3", kind = FormatKind.AUDIO, audioFormat = "wav")))
    }

    @Test
    fun fakeEngineCapturesOnlyCanonicalUrlAndSingleRequest() = kotlinx.coroutines.runBlocking {
        val fake = FakeEngine()
        val engine: DownloaderEngine = fake
        val shared = "  https://youtu.be/$id?si=tracking  "
        val valid = app.grabyt.core.ShareIntentParser.parse(
            app.grabyt.core.ShareIntentParser.ACTION_SEND,
            app.grabyt.core.ShareIntentParser.MIME_TEXT_PLAIN,
            shared,
        ) as app.grabyt.core.ShareIntentParser.Result.Accepted
        val req = request(url = app.grabyt.core.YouTubeUrlValidator.canonicalize(valid.rawText)!!, videoId = valid.videoId)
        engine.initialize()
        val result = engine.download(req) {}
        assertTrue(result is EngineResult.Success)
        assertEquals(1, fake.requests.size)
        assertEquals(canonical, fake.requests.single().url)
        assertFalse(fake.requests.single().url.contains("si="))
        assertFalse(fake.requests.single().url.contains("tracking"))
    }
}
