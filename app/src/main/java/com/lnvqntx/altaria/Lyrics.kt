package com.lnvqntx.altaria

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.MetadataRetriever
import androidx.media3.extractor.metadata.id3.BinaryFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val SETTING_LYRICS_FOLDER = "lyricsFolder"
private const val MAX_LRC_BYTES = 1_000_000
private const val READ_TIMEOUT_S = 15L

/** [timeMs] is null when the lyrics have no times. */
data class LyricLine(val timeMs: Long?, val text: String)

data class Lyrics(val lines: List<LyricLine>) {
    val isTimed: Boolean get() = lines.firstOrNull()?.timeMs != null

    /** The line being sung, or -1 before the first. */
    fun lineAt(positionMs: Long): Int = lines.indexOfLast { it.timeMs != null && it.timeMs <= positionMs }
}

private val TimeTag = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
private val OffsetTag = Regex("""\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)
private val InfoTag = Regex("""^\[[a-zA-Z#]+:.*]$""")
private val WordTime = Regex("""<\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?>""")

/** Reads plain lyrics as well as the .lrc format, which has a time in front of every line. */
fun parseLyrics(text: String): Lyrics? {
    // A positive offset makes the lyrics appear sooner.
    val offset = OffsetTag.find(text)?.groupValues?.get(1)?.toLongOrNull() ?: 0
    val rows = text.removePrefix("\uFEFF").lines().map(String::trim)
    val timed = rows.flatMap { row ->
        // One line can be sung at several times.
        val times = generateSequence(TimeTag.matchAt(row, 0)) { TimeTag.matchAt(row, it.range.last + 1) }
            .toList()
        val words = row.substring(times.lastOrNull()?.range?.last?.plus(1) ?: 0)
            .replace(WordTime, "").trim()
        times.map { LyricLine((timeOf(it) - offset).coerceAtLeast(0), words) }
    }
    if (timed.any { it.text.isNotEmpty() }) return Lyrics(timed.sortedBy { it.timeMs })
    val plain = rows.filterNot(InfoTag::matches)
        .dropWhile(String::isEmpty).dropLastWhile(String::isEmpty)
    return if (plain.isEmpty() || timed.isNotEmpty()) null else Lyrics(plain.map { LyricLine(null, it) })
}

private fun timeOf(tag: MatchResult): Long {
    val (minutes, seconds, fraction) = tag.destructured
    // ".5" is half a second, ".05" a twentieth.
    return (minutes.toLong() * 60 + seconds.toLong()) * 1000 + fraction.padEnd(3, '0').toLong()
}

/** The lyrics inside a song file, from any of the ways that files store them. */
@OptIn(UnstableApi::class)
fun lyricsIn(metadata: List<Metadata>): Lyrics? {
    val found = metadata.flatMap { data -> List(data.length()) { data.get(it) } }.mapNotNull { entry ->
        when (entry) {
            is BinaryFrame -> when (entry.id) {
                "USLT", "ULT" -> plainFrame(entry.data)?.let(::parseLyrics)
                "SYLT", "SLT" -> timedFrame(entry.data)
                else -> null
            }
            // MP4 files.
            is TextInformationFrame ->
                if (entry.id == "USLT") entry.values.firstOrNull()?.let(::parseLyrics) else null
            // FLAC, Ogg and Opus files.
            is VorbisComment -> when (entry.key.uppercase()) {
                "LYRICS", "UNSYNCEDLYRICS", "SYNCEDLYRICS" -> parseLyrics(entry.value)
                else -> null
            }
            else -> null
        }
    }
    return found.firstOrNull { it.isTimed } ?: found.firstOrNull()
}

private fun id3Charset(code: Byte): Charset? = when (code.toInt()) {
    0 -> Charsets.ISO_8859_1
    1 -> Charsets.UTF_16
    2 -> Charsets.UTF_16BE
    3 -> Charsets.UTF_8
    else -> null
}

/** Where the text that starts at [from] ends, and where the next thing starts. */
private fun textEnd(data: ByteArray, from: Int, charset: Charset): Pair<Int, Int> {
    val width = if (charset == Charsets.UTF_16 || charset == Charsets.UTF_16BE) 2 else 1
    var at = from
    while (at + width <= data.size) {
        if ((0 until width).all { data[at + it] == 0.toByte() }) return at to at + width
        at += width
    }
    return data.size to data.size
}

/** Text encoding, three letters for the language, a description, and then the lyrics. */
private fun plainFrame(data: ByteArray): String? {
    if (data.size < 5) return null
    val charset = id3Charset(data[0]) ?: return null
    val (_, start) = textEnd(data, 4, charset)
    val (end, _) = textEnd(data, start, charset)
    return String(data, start, end - start, charset)
}

/** Encoding, language, unit of time, kind of text, a description, then text and time in turns. */
private fun timedFrame(data: ByteArray): Lyrics? {
    val usesMilliseconds = data.size > 6 && data[4].toInt() == 2
    val isLyrics = data.size > 6 && data[5].toInt() == 1
    val charset = if (usesMilliseconds && isLyrics) id3Charset(data[0]) else null
    if (charset == null) return null
    var (_, at) = textEnd(data, 6, charset)
    // Pieces can be single words; a new line starts with a line break.
    val lines = mutableListOf<LyricLine>()
    while (at < data.size) {
        val (end, timeAt) = textEnd(data, at, charset)
        if (timeAt + 4 > data.size) break
        val text = String(data, at, end - at, charset)
        val time = ByteBuffer.wrap(data, timeAt, 4).int.toLong() and 0xFFFFFFFFL
        val startsLine = text.startsWith('\n') || text.startsWith('\r')
        val last = lines.lastOrNull()
        if (last != null && !startsLine && lines.size > 1) {
            lines[lines.lastIndex] = last.copy(text = last.text + text)
        } else {
            lines += LyricLine(time, text.trim('\n', '\r'))
        }
        at = timeAt + 4
    }
    return if (lines.any { it.text.isNotBlank() }) Lyrics(lines.map { it.copy(text = it.text.trim()) }) else null
}

/** Only from the song file or an .lrc file with the same name. Never from the internet. */
@OptIn(UnstableApi::class)
suspend fun loadLyrics(context: Context, song: Song): Lyrics? {
    if (song.audius != null) return null
    return withContext(Dispatchers.IO) {
        val path = pathOf(context, song.id)
        val beside = path?.let { lrcBeside(context, it.substringBeforeLast('.') + ".lrc") }
        if (beside?.isTimed == true) return@withContext beside
        val inside = runCatching {
            val tracks = MetadataRetriever.retrieveMetadata(context, MediaItem.fromUri(songUri(song.id)))
                .get(READ_TIMEOUT_S, TimeUnit.SECONDS)
            val formats = List(tracks.length) { tracks.get(it) }
                .flatMap { group -> List(group.length) { group.getFormat(it) } }
            lyricsIn(formats.mapNotNull { it.metadata })
        }.getOrNull()
        if (inside?.isTimed == true) inside else beside ?: inside
    }
}

private fun pathOf(context: Context, songId: Long): String? = runCatching {
    @Suppress("DEPRECATION")
    context.contentResolver
        .query(songUri(songId), arrayOf(MediaStore.Audio.Media.DATA), null, null, null)
        ?.use { if (it.moveToFirst()) it.getString(0) else null }
}.getOrNull()

/** Newer Android versions may hide the file from the app, unless its folder was chosen once. */
private fun lrcBeside(context: Context, path: String): Lyrics? {
    val candidates = sequence<() -> InputStream?> {
        yield { File(path).takeIf(File::canRead)?.inputStream() }
        val folder = settingsOf(context).getString(SETTING_LYRICS_FOLDER, null)?.let(Uri::parse)
        if (folder != null) {
            val folderId = DocumentsContract.getTreeDocumentId(folder)
            val inOwnFolder = "${folderId.trimEnd('/')}/${path.substringAfterLast('/')}"
            for (id in listOfNotNull(documentIdOf(path), inOwnFolder)) {
                val file = DocumentsContract.buildDocumentUriUsingTree(folder, id)
                yield { context.contentResolver.openInputStream(file) }
            }
        }
    }
    return candidates.firstNotNullOfOrNull { open ->
        runCatching { open()?.use { parseLyrics(textOf(it.readNBytesCompat(MAX_LRC_BYTES))) } }.getOrNull()
    }
}

private fun InputStream.readNBytesCompat(limit: Int): ByteArray {
    val bytes = ByteArray(limit)
    var size = 0
    while (size < limit) {
        val read = read(bytes, size, limit - size)
        if (read < 0) break
        size += read
    }
    return bytes.copyOf(size)
}

/** How Android's file chooser names a file: "primary:Music/Song.lrc". */
fun documentIdOf(path: String): String? {
    val parts = path.removePrefix("/storage/").takeIf { it != path } ?: return null
    return if (parts.startsWith("emulated/0/")) {
        "primary:" + parts.removePrefix("emulated/0/")
    } else {
        parts.replaceFirst('/', ':')
    }
}

private fun textOf(bytes: ByteArray): String {
    val isUtf16 = bytes.size >= 2 &&
        (bytes[0] to bytes[1]).let { it == (0xFF.toByte() to 0xFE.toByte()) || it == (0xFE.toByte() to 0xFF.toByte()) }
    if (isUtf16) return String(bytes, Charsets.UTF_16)
    return try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) {
        String(bytes, Charset.forName("windows-1252"))
    }
}

fun hasLyricsFolder(context: Context) = settingsOf(context).contains(SETTING_LYRICS_FOLDER)

/** Keeps access to the folder after a restart. */
fun rememberLyricsFolder(context: Context, folder: Uri) {
    context.contentResolver.takePersistableUriPermission(folder, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    settingsOf(context).edit().putString(SETTING_LYRICS_FOLDER, folder.toString()).apply()
}
