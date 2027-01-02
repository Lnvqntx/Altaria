package com.lnvqntx.altaria

import androidx.media3.common.Metadata
import androidx.media3.extractor.metadata.id3.BinaryFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LyricsTest {
    private fun timed(vararg lines: Pair<Long, String>) = Lyrics(lines.map { LyricLine(it.first, it.second) })

    @Test
    fun timedLyricsAreReadInOrder() {
        val lyrics = parseLyrics(
            "\uFEFF[ti:Drift]\n[00:12.50]Second\r\n[00:05]First\n[01:00.5][00:20.05]Again\n[00:30.123]\n",
        )
        assertEquals(
            timed(5_000L to "First", 12_500L to "Second", 20_050L to "Again", 30_123L to "", 60_500L to "Again"),
            lyrics,
        )
        assertEquals(-1, lyrics!!.lineAt(4_999))
        assertEquals(0, lyrics.lineAt(5_000))
        assertEquals(4, lyrics.lineAt(999_999))
    }

    @Test
    fun offsetAndWordTimesAreUnderstood() {
        assertEquals(
            timed(9_500L to "Soft clouds"),
            parseLyrics("[offset:+500]\n[00:10.00]<00:10.00>Soft <00:10.90>clouds"),
        )
    }

    @Test
    fun plainLyricsKeepTheirVerses() {
        assertEquals(
            listOf("One", "", "Two [x2]"),
            parseLyrics("\n[ar:Someone]\nOne\n\nTwo [x2]\n\n")?.lines?.map { it.text },
        )
        assertNull(parseLyrics("  \n "))
        assertNull(parseLyrics("[00:01.00]\n[00:02.00]"))
    }

    @Test
    fun lyricsInsideSongFilesAreFound() {
        val description = byteArrayOf(0)
        val latin = byteArrayOf(0) + "eng".toByteArray() + description + "Plain wörds".toByteArray(Charsets.ISO_8859_1)
        assertEquals("Plain wörds", lyricsIn(listOf(Metadata(BinaryFrame("USLT", latin))))?.lines?.single()?.text)

        // Two zero bytes end each text, and the first is only the description.
        val wide = byteArrayOf(1) + "eng".toByteArray() +
            byteArrayOf(-1, -2, 0, 0) + byteArrayOf(-1, -2) + "Nāc".toByteArray(Charsets.UTF_16LE)
        assertEquals("Nāc", lyricsIn(listOf(Metadata(BinaryFrame("USLT", wide))))?.lines?.single()?.text)

        fun at(ms: Int) = ByteBuffer.allocate(4).putInt(ms).array()
        val synced = byteArrayOf(3) + "eng".toByteArray() + byteArrayOf(2, 1, 0) +
            "First".toByteArray() + 0 + at(1_000) + "\nSec".toByteArray() + 0 + at(2_000) +
            "ond".toByteArray() + 0 + at(2_300)
        val both = Metadata(BinaryFrame("USLT", latin), BinaryFrame("SYLT", synced))
        assertEquals(timed(1_000L to "First", 2_000L to "Second"), lyricsIn(listOf(both)))

        val flac = Metadata(VorbisComment("LYRICS", "[00:01.00]Hey"))
        assertEquals(timed(1_000L to "Hey"), lyricsIn(listOf(flac)))
        // Broken frames must not crash.
        for (size in 0..8) assertNull(lyricsIn(listOf(Metadata(BinaryFrame("SYLT", ByteArray(size))))))
    }

    @Test
    fun filesAreFoundInTheChosenFolder() {
        assertEquals("primary:Music/A/b.lrc", documentIdOf("/storage/emulated/0/Music/A/b.lrc"))
        assertEquals("12AB-34CD:Music/b.lrc", documentIdOf("/storage/12AB-34CD/Music/b.lrc"))
        assertNull(documentIdOf("/music/b.lrc"))
    }
}
