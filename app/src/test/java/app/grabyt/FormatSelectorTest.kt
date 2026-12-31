package app.grabyt

import app.grabyt.core.FormatSelector
import app.grabyt.engine.FormatKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatSelectorTest {
    @Test
    fun defaultChoicesCoverVideoResolutionsAndAudioFormats() {
        val choices = FormatSelector.defaultChoices()
        assertEquals(6, choices.size)
        val video = choices.filter { it.kind == FormatKind.VIDEO }
        assertEquals(listOf("1080p", "720p", "480p", "360p"), video.map { it.resolution })
        val audio = choices.filter { it.kind == FormatKind.AUDIO }
        assertEquals(listOf("m4a", "mp3"), audio.map { it.container })
        assertTrue(choices.all { it.container in setOf("mp4", "m4a", "mp3") })
    }

    @Test
    fun videoSelectorRespectsResolutionCapWithFallbacks() {
        for (res in listOf("1080p", "720p", "480p", "360p")) {
            val choice = FormatSelector.videoChoice(res)
            val sel = FormatSelector.forChoice(choice)
            assertEquals(FormatKind.VIDEO, sel.kind)
            assertEquals("mp4", sel.container)
            assertNull(sel.audioFormat)
            val h = res.removeSuffix("p")
            assertTrue("cap $h missing: ${sel.selector}", sel.selector.startsWith("bv*[height<=$h]"))
            // MP4/H.264+M4A first, then progressive MP4, then best video+audio <= cap.
            assertTrue(sel.selector.contains("+ba[ext=m4a]"))
            assertTrue(sel.selector.contains("b[height<=$h][ext=mp4]"))
            assertTrue(sel.selector.contains("bv*[height<=$h]+ba[ext=m4a]"))
            assertEquals("vcodec:h264,acodec:m4a,ext:mp4:m4a", sel.sort)
            assertTrue(sel.selector.split('/').none { it.isBlank() })
        }
    }

    @Test
    fun videoSelectorFallsBackToBestAvailableUnderCap() {
        val sel = FormatSelector.forChoice(FormatSelector.videoChoice("720p"))
        // Every alternative is capped at 720p; there is no uncapped final "/b" fallback.
        assertTrue(sel.selector.split('/').all { it.contains("height<=720") })
        assertEquals("720p", FormatSelector.videoChoice("720p").resolution)
        assertEquals(720, FormatSelector.videoChoice("720p").height)
    }

    @Test
    fun audioM4ASelectsAudioOnlyAndM4AOutput() {
        val sel = FormatSelector.forChoice(FormatSelector.audioChoice("m4a"))
        assertEquals(FormatKind.AUDIO, sel.kind)
        assertEquals("m4a", sel.container)
        assertEquals("m4a", sel.audioFormat)
        assertEquals("ba[ext=m4a]/ba", sel.selector)
        assertNull(sel.sort)
    }

    @Test
    fun audioMp3SelectsAudioOnlyAndMp3Transcode() {
        val sel = FormatSelector.forChoice(FormatSelector.audioChoice("mp3"))
        assertEquals(FormatKind.AUDIO, sel.kind)
        assertEquals("mp3", sel.container)
        assertEquals("mp3", sel.audioFormat)
        assertEquals("ba[ext=m4a]/ba", sel.selector)
    }

    @Test
    fun unknownAudioContainerFallsBackToM4A() {
        val sel = FormatSelector.forChoice(FormatSelector.audioChoice("ogg"))
        assertEquals("m4a", sel.container)
        assertEquals("m4a", sel.audioFormat)
        assertEquals("m4a", FormatSelector.audioChoice(null).container)
    }

    @Test
    fun unknownResolutionFallsBackTo720p() {
        assertEquals(720, FormatSelector.heightFor("4320p"))
        assertEquals(720, FormatSelector.heightFor(null))
        assertEquals("720p", FormatSelector.videoChoice("bogus").resolution)
        assertEquals("720p", FormatSelector.videoChoice(null).resolution)
    }

    @Test
    fun settingsMapToFormatChoice() {
        val video = FormatSelector.fromSettings("video", "480p")
        assertEquals(FormatKind.VIDEO, video.kind)
        assertEquals("480p", video.resolution)
        val audio = FormatSelector.fromSettings("audio", "mp3")
        assertEquals(FormatKind.AUDIO, audio.kind)
        assertEquals("mp3", audio.container)
        val audioDefault = FormatSelector.fromSettings("audio", "720p")
        assertEquals("m4a", audioDefault.container)
    }
}
