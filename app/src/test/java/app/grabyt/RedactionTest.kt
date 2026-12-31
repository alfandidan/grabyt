package app.grabyt

import app.grabyt.core.ErrorMapper
import app.grabyt.core.FilenameSanitizer
import app.grabyt.data.DownloadItemFactory
import app.grabyt.data.FormatKindValues
import app.grabyt.data.DownloadSources
import app.grabyt.engine.EngineErrorCodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RedactionTest {
    private val sentinel = "SIG_SENTINEL_9f8e7d6c5b4a"
    private val signedUrl =
        "https://rr1---sn-abc.googlevideo.com/videoplayback?expire=1999999999&ip=203.0.113.9&id=o-abc&itag=22&sig=$sentinel&signature=$sentinel&token=$sentinel&sparams=expire,ip&file=video.mp4"

    @Test
    fun redactStripsSignedUrlsAndTokenValues() {
        val raw = "ERROR: unable to download $signedUrl (HTTP 403)"
        val out = ErrorMapper.redact(raw)
        assertFalse(out.contains(sentinel))
        assertFalse(out.contains("googlevideo"))
        assertFalse(out.contains("expire="))
        assertFalse(out.contains("signature="))
        assertFalse(out.contains("token="))
        assertTrue(out.contains("[link]"))
        assertTrue(out.length <= 300)
    }

    @Test
    fun redactHandlesBareHostsBareParamsAndControlCharacters() {
        assertFalse(ErrorMapper.redact("see youtube.com/watch?v=abc&sig=$sentinel").contains(sentinel))
        assertFalse(ErrorMapper.redact("retry token=$sentinel failed").contains(sentinel))
        assertFalse(ErrorMapper.redact("Authorization: Bearer $sentinel").contains(sentinel))
        val cleaned = ErrorMapper.redact("line1\nline2\r\n\u0000\u202E $sentinel")
        assertFalse(cleaned.contains("\n"))
        assertFalse(cleaned.contains("\u0000"))
        assertTrue(cleaned.length <= 300)
    }

    @Test
    fun classifyNeverReturnsRawOutputAndKeepsPlainCopy() {
        val raw = "ERROR: unable to download $signedUrl ; requested format is not available"
        val err = ErrorMapper.classify(raw, exitCode = 1)
        assertEquals(ErrorMapper.ENGINE_OUTDATED, err.code)
        assertFalse(err.message.contains(sentinel))
        assertEquals("Download engine outdated. Update engine.", err.userFacingCopy)
        assertTrue(err.recoverable)
        // Detail is short diagnostic text, not stderr.
        assertEquals("exit=1", err.message)
    }

    @Test
    fun classifyCoversTaxonomy() {
        assertEquals(ErrorMapper.CANCELLED_BY_USER, ErrorMapper.classify("anything", cancelled = true).code)
        assertEquals(ErrorMapper.INVALID_URL, ErrorMapper.classify("ERROR: Invalid YouTube link").code)
        assertEquals(ErrorMapper.VIDEO_UNAVAILABLE, ErrorMapper.classify("ERROR: Private video. Sign in if you've been granted access").code)
        assertEquals(ErrorMapper.VIDEO_UNAVAILABLE, ErrorMapper.classify("Video unavailable").code)
        assertEquals(ErrorMapper.DISK_FULL, ErrorMapper.classify("OSError: [Errno 28] No space left on device").code)
        assertEquals(ErrorMapper.FFMPEG_MERGE_ERROR, ErrorMapper.classify("ERROR: ffmpeg exited with code 1 while merging").code)
        assertEquals(ErrorMapper.TIMEOUT, ErrorMapper.classify("Download timed out").code)
        assertEquals(ErrorMapper.STORAGE_PERMISSION_DENIED, ErrorMapper.classify("java.lang.SecurityException: Permission denied").code)
        assertEquals(ErrorMapper.OFFLINE_NO_WIFI, ErrorMapper.classify("Network is unreachable").code)
        assertEquals(ErrorMapper.ENGINE_OUTDATED, ErrorMapper.classify("Sign in to confirm you're not a bot").code)
        assertEquals(ErrorMapper.UNKNOWN_ERROR, ErrorMapper.classify("something odd happened").code)
        assertEquals("Invalid YouTube link.", ErrorMapper.copyFor(ErrorMapper.INVALID_URL))
        assertFalse(ErrorMapper.isRecoverable(ErrorMapper.INVALID_URL))
        assertTrue(ErrorMapper.isRecoverable(ErrorMapper.TIMEOUT))
        assertTrue(ErrorMapper.isRecoverable(ErrorMapper.OFFLINE_NO_WIFI))
    }

    @Test
    fun persistenceMessageNeverKeepsSentinel() {
        val raw = "ERROR: HTTP 403 for $signedUrl"
        for (code in listOf(
            ErrorMapper.ENGINE_OUTDATED, ErrorMapper.OFFLINE_NO_WIFI, ErrorMapper.UNKNOWN_ERROR,
            ErrorMapper.FFMPEG_MERGE_ERROR, ErrorMapper.TIMEOUT, null, "BOGUS",
        )) {
            val msg = ErrorMapper.safeForPersistence(raw, code)
            assertFalse("sentinel leaked for $code", msg.contains(sentinel))
            assertFalse(msg.contains("googlevideo"))
            assertTrue(msg.isNotBlank())
            assertTrue(msg.length <= 300)
        }
        assertEquals("Cancelled.", ErrorMapper.safeForPersistence("", ErrorMapper.CANCELLED_BY_USER))
        // Engine-level sanitizer also strips it.
        assertFalse(EngineErrorCodes.sanitizeDetail(raw).contains(sentinel))
        assertFalse(EngineErrorCodes.of(EngineErrorCodes.UNKNOWN_ERROR, raw).message.contains(sentinel))
    }

    @Test
    fun entityFactoryAcceptsOnlySafeFieldsAndStoresNoSignedUrl() {
        val normalized = "https://www.youtube.com/watch?v=dQw4w9WgXcQ"
        val safeMessage = ErrorMapper.safeForPersistence("upstream said: $signedUrl token=$sentinel", ErrorMapper.ENGINE_OUTDATED)
        val entity = DownloadItemFactory.newQueued(
            originalUrl = normalized,
            normalizedUrl = normalized,
            videoId = "dQw4w9WgXcQ",
            title = "Safe title",
            durationSeconds = 213,
            formatKind = FormatKindValues.VIDEO,
            resolution = "720p",
            container = "mp4",
            source = DownloadSources.SHARE,
            autoDownload = false,
            wifiOnly = true,
            now = 1_700_000_000_000,
        )
        val failed = entity.copy(status = "FAILED", errorCode = ErrorMapper.ENGINE_OUTDATED, errorMessage = safeMessage)
        val serialized = failed.toString()
        assertFalse(serialized.contains(sentinel))
        assertFalse(serialized.contains("googlevideo"))
        assertFalse(serialized.contains("signature="))
        assertFalse(failed.normalizedUrl.contains("&"))
        assertEquals(normalized, failed.normalizedUrl)
        assertEquals("QUEUED", entity.status)
        assertEquals("video", entity.formatKind)
        assertEquals("share", entity.source)
        assertEquals(0, entity.bytesTransferred)
        assertFalse(entity.autoDownload)
        assertTrue(entity.wifiOnly)
        assertEquals(null, entity.outputUri)
        assertEquals(null, entity.errorCode)
        // The factory has no parameter for signed URLs or headers at all.
        val params = DownloadItemFactory::class.java.declaredMethods
            .first { it.name == "newQueued" }.parameters.map { it.name.lowercase() }
        assertFalse(params.any { it.contains("sign") || it.contains("header") || it.contains("stream") || it.contains("token") })
    }

    @Test
    fun filenamesNeverCarrySignedUrlDataOrSentinel() {
        val title = "My video $signedUrl"
        val out = FilenameSanitizer.displayName(title, "mp4", "dQw4w9WgXcQ")
        assertFalse(out.contains(sentinel))
        assertFalse(out.contains("googlevideo"))
        assertFalse(out.contains("://"))
        assertTrue(out.endsWith(".mp4"))
        assertTrue(out.length <= 120)
    }

    @Test
    fun notificationTitleTruncatesAndStripsControlCharacters() {
        val title = "A".repeat(200) + "\n\u0000$sentinel"
        val out = ErrorMapper.truncateForNotification(title)
        assertFalse(out.contains("\n"))
        assertFalse(out.contains("\u0000"))
        assertTrue(out.length <= 60)
        assertEquals("GrabYT", ErrorMapper.truncateForNotification("   "))
    }
}
