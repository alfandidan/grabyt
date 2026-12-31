package app.grabyt

import app.grabyt.core.ShareIntentParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareIntentParserTest {
    private val id = "dQw4w9WgXcQ"
    private val send = ShareIntentParser.ACTION_SEND
    private val plain = ShareIntentParser.MIME_TEXT_PLAIN

    private fun accepted(text: String?, mime: String? = plain, action: String? = send): ShareIntentParser.Result.Accepted {
        val r = ShareIntentParser.parse(action, mime, text)
        assertTrue("expected accepted for $text but was $r", r is ShareIntentParser.Result.Accepted)
        return r as ShareIntentParser.Result.Accepted
    }

    private fun rejected(text: String?, mime: String? = plain, action: String? = send) {
        val r = ShareIntentParser.parse(action, mime, text)
        assertTrue("expected rejected for $text but was $r", r is ShareIntentParser.Result.Rejected)
    }

    @Test
    fun acceptsSingleValidUrl() {
        val r = accepted("  https://youtu.be/$id?si=track  ")
        assertEquals("https://www.youtube.com/watch?v=$id", r.canonicalUrl)
        assertEquals(id, r.videoId)
        assertEquals("https://youtu.be/$id?si=track", r.rawText)

        val shorts = accepted("https://www.youtube.com/shorts/$id")
        assertEquals(id, shorts.videoId)
    }

    @Test
    fun acceptsStreamTextOnlyWhenItIsAUrl() {
        val r = ShareIntentParser.parse(send, plain, null, "https://youtu.be/$id")
        assertTrue(r is ShareIntentParser.Result.Accepted)
        assertEquals(id, (r as ShareIntentParser.Result.Accepted).videoId)
    }

    @Test
    fun rejectsWrongAction() {
        rejected("https://youtu.be/$id", plain, "android.intent.action.VIEW")
        rejected("https://youtu.be/$id", plain, "android.intent.action.SEND_MULTIPLE")
        rejected("https://youtu.be/$id", plain, null)
        rejected("https://youtu.be/$id", plain, "android.intent.action.SENDTO")
    }

    @Test
    fun rejectsWrongMimeType() {
        rejected("https://youtu.be/$id", "text/html")
        rejected("https://youtu.be/$id", "*/*")
        rejected("https://youtu.be/$id", "text/plain; charset=utf-8")
        rejected("https://youtu.be/$id", null)
    }

    @Test
    fun rejectsEmptyMultipleUrlsProseAndOversizedText() {
        rejected(null)
        rejected("")
        rejected("    ")
        rejected("https://youtu.be/$id https://youtu.be/abcdefghijk")
        rejected("https://youtu.be/$id\nhttps://youtu.be/abcdefghijk")
        rejected("Watch this https://youtu.be/$id")
        rejected("https://youtu.be/$id is great")
        rejected("https://youtu.be/$id & more")
        rejected("https://youtu.be/$id" + " ".repeat(2100))
        rejected("x".repeat(2049))
        rejected("https://youtu.be/$id&pad=" + "a".repeat(2048))
    }

    @Test
    fun rejectsDangerousSchemesAndBadHosts() {
        rejected("javascript:alert(1)")
        rejected("file:///sdcard/a.mp4")
        rejected("content://media/external/audio/1")
        rejected("http://youtu.be/$id")
        rejected("https://evil.com/watch?v=$id")
        rejected("https://www.youtube.com.evil.com/watch?v=$id")
        rejected("https://user@youtu.be/$id")
        rejected("https://www.youtube.com/playlist?list=PL1")
    }
}
