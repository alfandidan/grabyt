package app.grabyt

import app.grabyt.core.FilenameSanitizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FilenameSanitizerTest {
    private val id = "dQw4w9WgXcQ"

    private fun name(title: String?, container: String = "mp4"): String =
        FilenameSanitizer.displayName(title, container, id)

    @Test
    fun adversarialTitlesStayBoundedAndSafe() {
        val inputs = listOf(
            "../../x",
            "../../../../etc/passwd",
            "..",
            ".",
            "/",
            "\\",
            "a/b\\c:d*e?f\"g<h>i|j",
            "NUL\u0000byte",
            "line\nbreak\r\nreturn\ttab",
            "bidi \u202Eevil\u202D \u2066isolate\u2069 \u200F",
            "CON",
            "com1",
            "LPT9",
            "",
            "   ",
            "...",
            "a".repeat(10_000),
            "\uD83D\uDE00".repeat(3000),
            "   .hidden. name.   ",
        )
        for (input in inputs) {
            val out = name(input)
            assertTrue("empty output for $input", out.isNotEmpty())
            assertTrue("too many chars (${out.length}) for $input", out.length <= 120)
            assertTrue("too many bytes for $input", out.toByteArray(Charsets.UTF_8).size <= 180)
            assertTrue("bad extension for $input: $out", out.endsWith(".mp4"))
            assertFalse("separator leaked: $out", out.contains('/') || out.contains('\\'))
            assertFalse("colon leaked: $out", out.contains(':'))
            assertFalse("reserved leaked: $out", out.any { it in "*?\"<>|" })
            assertFalse("control leaked: $out", out.any { it.code < 0x20 || it.code == 0x7F })
            assertFalse("bidi leaked: $out", out.any { it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' || it == '\u200F' || it == '\u200E' })
            assertFalse("dot-dot leaked: $out", out.contains(".."))
            assertFalse("leading dot: $out", out.startsWith(".") || out.startsWith(" "))
            assertFalse("trailing dot/space: $out", out.dropLast(4).endsWith(".") || out.dropLast(4).endsWith(" "))
            assertFalse("device name: $out", out.dropLast(4).uppercase() in setOf("CON", "PRN", "AUX", "NUL", "COM1", "LPT1"))
            // Valid UTF-16: no dangling surrogate at the truncation boundary.
            var k = 0
            while (k < out.length) {
                val ch = out[k]
                if (Character.isHighSurrogate(ch)) {
                    assertTrue("dangling high surrogate in $out", k + 1 < out.length && Character.isLowSurrogate(out[k + 1]))
                    k += 2
                } else {
                    assertFalse("dangling low surrogate in $out", Character.isLowSurrogate(ch))
                    k++
                }
            }
        }
    }

    @Test
    fun emptyOrDotTitlesUseFixedFallback() {
        assertEquals("video_$id.mp4", name(""))
        assertEquals("video_$id.mp4", name("   "))
        assertEquals("video_$id.mp4", name(".."))
        assertEquals("video_$id.mp4", name("../../"))
        assertEquals("video_$id.mp4", name("CON"))
    }

    @Test
    fun traversalSeparatorsAreRemovedNotPreserved() {
        val out = name("../../x")
        assertFalse(out.contains(".."))
        assertFalse(out.contains("/"))
        assertTrue(out.startsWith("x"))
        val evil = name("song/../../evil")
        assertFalse(evil.contains("/"))
        assertFalse(evil.contains(".."))
    }

    @Test
    fun extensionComesOnlyFromFixedMap() {
        assertEquals("Title.m4a", name("Title", "m4a"))
        assertEquals("Title.mp3", name("Title", "mp3"))
        assertEquals("Title.exe.mp4", name("Title.exe", "mp4"))
        assertTrue(name("Title.sh", "sh").endsWith(".mp4"))
        assertFalse(name("Title.sh", "sh").endsWith(".sh"))
    }

    @Test
    fun multilingualTitlesAreNormalized() {
        assertEquals("Café del Mar.mp3", name("Café del Mar", "mp3"))
        assertEquals("日本語の曲.m4a", name("日本語の曲", "m4a"))
    }

    @Test
    fun longNameTruncatesOnCodePointBoundary() {
        val out = name("\uD83C\uDFB5".repeat(1000) + " end", "mp3")
        assertTrue(out.endsWith(".mp3"))
        assertTrue(out.toByteArray(Charsets.UTF_8).size <= 180)
        // Ensure no unpaired surrogate survived the cut.
        var i = 0
        while (i < out.length) {
            val c = out[i]
            if (Character.isHighSurrogate(c)) {
                assertTrue(i + 1 < out.length && Character.isLowSurrogate(out[i + 1]))
                i += 2
            } else {
                assertFalse(Character.isLowSurrogate(c))
                i++
            }
        }
    }

    @Test
    fun collisionAppendsNumericSuffixBeforeExtensionAndNeverOverwrites() {
        val existing = mutableSetOf("Holiday.mp4")
        val second = FilenameSanitizer.uniqueDisplayName("Holiday", "mp4", id) { it in existing }
        assertEquals("Holiday (2).mp4", second)
        existing += second
        val third = FilenameSanitizer.uniqueDisplayName("Holiday", "mp4", id) { it in existing }
        assertEquals("Holiday (3).mp4", third)
        existing += third
        val fourth = FilenameSanitizer.uniqueDisplayName("Holiday", "mp4", id) { it in existing }
        assertEquals("Holiday (4).mp4", fourth)
    }

    @Test
    fun suffixedNamesStayWithinCaps() {
        val title = "X".repeat(500)
        val plain = FilenameSanitizer.displayName(title, "mp3", id)
        val candidate = FilenameSanitizer.uniqueDisplayName(title, "mp3", id) { it == plain }
        assertTrue(candidate.endsWith(" (2).mp3"))
        assertTrue(candidate.length <= 120)
        assertTrue(candidate.toByteArray(Charsets.UTF_8).size <= 180)
    }

    @Test
    fun internalNameDependsOnlyOnValidatedVideoId() {
        assertEquals("grabyt_$id", FilenameSanitizer.internalBaseName(id))
        assertEquals("grabyt_unknown", FilenameSanitizer.internalBaseName("../../etc/passwd"))
        assertEquals("grabyt_unknown", FilenameSanitizer.internalBaseName(""))
        assertEquals("grabyt_unknown", FilenameSanitizer.internalBaseName(".."))
    }
}
