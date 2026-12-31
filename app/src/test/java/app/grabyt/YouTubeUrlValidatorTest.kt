package app.grabyt

import app.grabyt.core.YouTubeUrlValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeUrlValidatorTest {
    private val id = "dQw4w9WgXcQ"
    private val canonical = "https://www.youtube.com/watch?v=$id"

    private fun assertValid(raw: String, expectedId: String = id) {
        val result = YouTubeUrlValidator.validate(raw)
        assertTrue("expected valid for $raw but was $result", result is YouTubeUrlValidator.Result.Valid)
        result as YouTubeUrlValidator.Result.Valid
        assertEquals(expectedId, result.videoId)
        assertEquals("https://www.youtube.com/watch?v=$expectedId", result.canonical)
    }

    private fun assertInvalid(raw: String?) {
        val result = YouTubeUrlValidator.validate(raw)
        assertTrue("expected invalid for $raw but was $result", result is YouTubeUrlValidator.Result.Invalid)
    }

    @Test
    fun acceptsAllSupportedValidFormats() {
        assertValid("https://www.youtube.com/watch?v=$id")
        assertValid("https://youtube.com/watch?v=$id")
        assertValid("https://m.youtube.com/watch?v=$id")
        assertValid("https://music.youtube.com/watch?v=$id")
        assertValid("https://youtu.be/$id")
        assertValid("https://www.youtube.com/shorts/$id")
        assertValid("https://m.youtube.com/shorts/$id")
        assertValid("  https://www.youtube.com/watch?v=$id  ")
    }

    @Test
    fun stripsTrackingParamsAndIgnoresListAndFragments() {
        assertValid("https://www.youtube.com/watch?v=$id&list=PL123&si=abc&utm_source=x&feature=share#t=10")
        assertValid("https://youtu.be/$id?si=secret&t=42")
        assertValid("https://music.youtube.com/watch?pp=ygU&v=$id&fbclid=xyz")
        assertValid("https://www.youtube.com:443/watch?v=$id")
    }

    @Test
    fun supportsIdsWithUnderscoreAndHyphen() {
        assertValid("https://youtu.be/a_B-cD12345", "a_B-cD12345")
        assertValid("https://www.youtube.com/watch?v=a_B-cD12345", "a_B-cD12345")
    }

    @Test
    fun rejectsNonHttpsAndDangerousSchemes() {
        assertInvalid("http://www.youtube.com/watch?v=$id")
        assertInvalid("javascript:alert(1)")
        assertInvalid("file:///etc/passwd")
        assertInvalid("content://media/external/video/1")
        assertInvalid("data:text/html,https://youtu.be/$id")
        assertInvalid("intent://www.youtube.com/watch?v=$id")
        assertInvalid("ftp://www.youtube.com/watch?v=$id")
        assertInvalid("HTTPS://www.youtube.com/watch?v=$id")
        assertInvalid("//www.youtube.com/watch?v=$id")
    }

    @Test
    fun rejectsOtherHostsLookalikesAndIps() {
        assertInvalid("https://vimeo.com/123456")
        assertInvalid("https://youtube.com.evil.com/watch?v=$id")
        assertInvalid("https://evil-youtube.com/watch?v=$id")
        assertInvalid("https://notyoutube.com/watch?v=$id")
        assertInvalid("https://www.youtube.com.attacker.test/watch?v=$id")
        assertInvalid("https://youtube-nocookie.com/watch?v=$id")
        assertInvalid("https://sub.www.youtube.com/watch?v=$id")
        assertInvalid("https://127.0.0.1/watch?v=$id")
        assertInvalid("https://[::1]/watch?v=$id")
        assertInvalid("https://youtu.be.evil.com/$id")
        assertInvalid("https://www.y0utube.com/watch?v=$id")
        assertInvalid("https://www.youtube.com%2eevil.com/watch?v=$id")
    }

    @Test
    fun rejectsCredentialsAndBadAuthorities() {
        assertInvalid("https://user@www.youtube.com/watch?v=$id")
        assertInvalid("https://user:pass@www.youtube.com/watch?v=$id")
        assertInvalid("https://www.youtube.com@evil.com/watch?v=$id")
        assertInvalid("https://www.youtube.com:8443/watch?v=$id")
        assertInvalid("https://www.youtube.com:80/watch?v=$id")
        assertInvalid("https://www.youtube.com./watch?v=$id")
        assertInvalid("https://www.youtube.com\\@evil.com/watch?v=$id")
    }

    @Test
    fun rejectsPlaylistsChannelsSearchRedirectEmbedLiveAndUnknownPaths() {
        assertInvalid("https://www.youtube.com/playlist?list=PL123")
        assertInvalid("https://www.youtube.com/watch?list=PL123")
        assertInvalid("https://www.youtube.com/channel/UC123")
        assertInvalid("https://www.youtube.com/@someone")
        assertInvalid("https://www.youtube.com/results?search_query=test")
        assertInvalid("https://www.youtube.com/redirect?q=https://youtu.be/$id")
        assertInvalid("https://www.youtube.com/embed/$id")
        assertInvalid("https://www.youtube.com/live/$id")
        assertInvalid("https://www.youtube.com/$id")
        assertInvalid("https://www.youtube.com/watch/$id")
        assertInvalid("https://www.youtube.com/watch?v=$id/extra")
        assertInvalid("https://www.youtube.com/shorts/$id/extra")
        assertInvalid("https://youtu.be/$id/extra")
        assertInvalid("https://youtu.be/")
        assertInvalid("https://www.youtube.com/watch/")
    }

    @Test
    fun rejectsMissingOrMalformedIds() {
        assertInvalid("https://www.youtube.com/watch")
        assertInvalid("https://www.youtube.com/watch?")
        assertInvalid("https://www.youtube.com/watch?v=")
        assertInvalid("https://www.youtube.com/watch?v=short")
        assertInvalid("https://www.youtube.com/watch?v=123456789012")
        assertInvalid("https://www.youtube.com/watch?v=abcdefghij!")
        assertInvalid("https://www.youtube.com/watch?v=abcdefghij%20")
        assertInvalid("https://www.youtube.com/watch?v=$id&v=abcdefghijk")
        assertInvalid("https://youtu.be/short")
        assertInvalid("https://youtu.be/123456789012")
        assertInvalid("https://www.youtube.com/shorts/short")
        assertInvalid("https://www.youtube.com/watch?V=$id")
    }

    @Test
    fun rejectsWhitespaceControlsBackslashNonAsciiAndOverlongPayloads() {
        assertInvalid(null)
        assertInvalid("")
        assertInvalid("   ")
        assertInvalid("https://www.youtube.com/watch?v=$id&x=1\nfoo")
        assertInvalid("https://www.youtube.com/watch?v=$id\nmore")
        assertInvalid("https://www.youtube.com/watch?v=$id\u0000")
        assertInvalid("https://www.youtube.com/watch?v=$id%0A")
        assertInvalid("https://www.youtube.com/watch?v=$id extra")
        assertInvalid("https://www.youtube.com/watch?v=$id\\extra")
        assertInvalid("https://www.youtube.com/watch?v=$id&x=\u0007")
        assertInvalid("https://www.youtube.com/watch?v=$id&x=ü")
        assertInvalid("https://youtube.com/watch?v=$id&pad=" + "a".repeat(2100))
        assertInvalid("https://www.youtube.com/watch?v=$id&pad=" + "a".repeat(2050))
    }
}
