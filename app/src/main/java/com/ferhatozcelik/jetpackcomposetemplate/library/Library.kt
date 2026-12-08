package com.ferhatozcelik.jetpackcomposetemplate.library

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.FileInfo
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.Modules
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.TagReader
import com.ferhatozcelik.jetpackcomposetemplate.playback.DecoderKind
import com.ferhatozcelik.jetpackcomposetemplate.playback.NativeDecoder
import com.ferhatozcelik.jetpackcomposetemplate.playback.byteSource
import com.ferhatozcelik.jetpackcomposetemplate.repeat.Entry
import java.io.FileInputStream

/**
 * A playable file and what is known about it. Text is null and numbers 0 when unknown.
 * [modified] is only for telling whether the file changed (its unit depends on where the
 * file was found).
 */
data class Track(
    val uri: Uri,
    override val title: String,
    override val artist: String?,
    override val durationMs: Long,
    override val album: String? = null,
    override val albumArtist: String? = null,
    override val genre: String? = null,
    override val year: Int = 0,
    override val trackNumber: Int = 0,
    override val discNumber: Int = 0,
    override val codec: String? = null,
    override val sampleRate: Int = 0,
    override val bitsPerSample: Int = 0,
    val channels: Int = 0,
    override val bitrate: Int = 0,
    override val sizeBytes: Long = 0,
    override val addedSec: Long = 0,
    val modified: Long = 0,
    override val fileName: String = "",
    override val folder: String = "",
    override val labels: List<String> = emptyList(),
) : SongFields {
    val id: String get() = uri.toString()

    /** In Android's media index (rather than from an added folder or "Open with"). */
    val isIndexed: Boolean get() = uri.authority == MediaStore.AUTHORITY

    /** The whole song, once, as a queue or playlist entry. */
    fun toEntry(): Entry = Entry.of(id, title, artist)

    /** This track as the listener edited it in the app. */
    fun withEdit(e: SongEdit): Track = copy(
        title = if (e.title == null) title else e.title.ifEmpty { fileName.substringBeforeLast('.').ifEmpty { title } },
        artist = edited(e.artist, artist),
        album = edited(e.album, album),
        albumArtist = edited(e.albumArtist, albumArtist),
        genre = edited(e.genre, genre),
        year = e.year ?: year,
        trackNumber = e.track ?: trackNumber,
        discNumber = e.disc ?: discNumber,
        labels = e.labels,
    )

    private fun edited(edit: String?, current: String?): String? = if (edit == null) current else edit.ifEmpty { null }

    /** This track with what the file itself says filled in; the file's tags win over the index's. */
    fun withFile(info: FileInfo): Track = copy(
        title = info.title ?: title,
        artist = info.artist ?: artist,
        album = info.album ?: album,
        albumArtist = info.albumArtist ?: albumArtist,
        genre = info.genre ?: genre,
        year = info.year.takeIf { it > 0 } ?: year,
        trackNumber = info.track.takeIf { it > 0 } ?: trackNumber,
        discNumber = info.disc.takeIf { it > 0 } ?: discNumber,
        // Android measures length by parsing the whole stream: keep its figure when it has one.
        durationMs = durationMs.takeIf { it > 0 } ?: info.durationMs,
        codec = info.codec ?: codec,
        sampleRate = info.sampleRate.takeIf { it > 0 } ?: sampleRate,
        bitsPerSample = info.bitsPerSample.takeIf { it > 0 } ?: bitsPerSample,
        channels = info.channels.takeIf { it > 0 } ?: channels,
        bitrate = bitrate.takeIf { it > 0 } ?: info.bitrate,
    )
}

/**
 * The music list: everything Android has indexed, plus the files in folders added in the
 * app. Android doesn't index tracker modules (.xm, .mod) or .spx files, so adding the folder
 * that holds them is how they show up. Tags come from Android's index; the app reads files
 * itself where the index has nothing (added folders) or lacks the artist or stream details.
 */
object Library {

    /** Extensions picked up from added folders. */
    val PLAYABLE_EXTENSIONS = setOf(
        "mp3", "m4a", "m4b", "aac", "wav", "flac", "ogg", "oga", "opus", "spx",
        "xm", "mod", "s3m", "it", "mptm",
    )

    /** Reads the whole library, unsorted, with [cache]d file tags applied. Blocking: call off the main thread. */
    fun load(context: Context, cache: Map<String, TagCache.Item>): List<Track> {
        val resolver = context.contentResolver
        val strings = HashMap<String, String>() // One copy of each repeated artist, album, genre…
        val indexed = queryMediaStore(resolver, strings)
        val seen = indexed.mapTo(HashSet()) { it.key }
        val fromFolders = FolderStore(context).folders()
            .flatMap { scanFolder(resolver, it) }
            .filter { seen.add(it.key) } // Skip files Android already listed, and duplicates.
        return applyCache((indexed + fromFolders).map { it.track }, cache)
    }

    /** [tracks] with the cached tags of files that haven't changed since they were read. */
    fun applyCache(tracks: List<Track>, cache: Map<String, TagCache.Item>): List<Track> =
        if (cache.isEmpty()) tracks else tracks.map { t -> cache[t.id]?.takeIf { it.matches(t) }?.let { t.withFile(it.info) } ?: t }

    /** Whether the app should read the file itself: Android's index has no artist or stream details for it. */
    fun needsFile(t: Track): Boolean = !t.isIndexed || t.artist == null || t.durationMs == 0L || t.sampleRate == 0

    /** What [track]'s file says about itself, or null if it can't be read. Blocking. */
    fun readFile(context: Context, track: Track): FileInfo? = runCatching {
        context.contentResolver.openFileDescriptor(track.uri, "r")?.use { pfd -> read(pfd, track.fileName) }
    }.getOrNull()

    private fun read(pfd: ParcelFileDescriptor, fileName: String): FileInfo? {
        val info = FileInputStream(pfd.fileDescriptor).channel.use { channel ->
            TagReader.read(channel.byteSource(), channel.size(), fileName)
        } ?: return null
        if (info.codec !in Modules.CODECS || info.durationMs > 0) return info
        // A module's length is known only by playing it through, which libopenmpt does quickly.
        val length = NativeDecoder.open(DecoderKind.MODULE, pfd.fd)?.use { d ->
            if (d.sampleRate > 0) d.totalFrames * 1000 / d.sampleRate else 0L
        } ?: 0L
        return info.copy(durationMs = length)
    }

    /**
     * A single file another app asked to open. Only its name is known up front; ExoPlayer
     * reads the title, artist and length from the file's own tags once it plays. Blocking.
     */
    fun single(context: Context, uri: Uri): Track {
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment ?: uri.toString()
        return Track(uri, name.substringBeforeLast('.'), artist = null, durationMs = 0, fileName = name)
    }

    /** A file outside the library, with its own tags read, for the details screen. Blocking. */
    fun describe(context: Context, uri: Uri): Track {
        val track = single(context, uri)
        return readFile(context, track)?.let(track::withFile) ?: track
    }

    /** A file's name and size: enough to spot the same file reached two ways. */
    private class Found(val track: Track, val key: String)

    private val BASE_COLUMNS = arrayOf(
        MediaStore.Audio.Media._ID,
        MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ARTIST,
        MediaStore.Audio.Media.ALBUM,
        MediaStore.Audio.Media.ALBUM_ARTIST,
        MediaStore.Audio.Media.GENRE,
        MediaStore.Audio.Media.YEAR,
        MediaStore.Audio.Media.TRACK,
        MediaStore.Audio.Media.DURATION,
        MediaStore.Audio.Media.SIZE,
        MediaStore.Audio.Media.DATE_ADDED,
        MediaStore.Audio.Media.DATE_MODIFIED,
        MediaStore.Audio.Media.DISPLAY_NAME,
        MediaStore.Audio.Media.RELATIVE_PATH,
        MediaStore.Audio.Media.BITRATE,
    )

    /** New in Android 16; asked for separately in case a phone's media index doesn't have them yet. */
    private val STREAM_COLUMNS = arrayOf(MediaStore.Audio.Media.SAMPLERATE, MediaStore.Audio.Media.BITS_PER_SAMPLE)

    private fun queryMediaStore(resolver: ContentResolver, strings: HashMap<String, String>): List<Found> {
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
        val uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val cursor = runCatching { resolver.query(uri, BASE_COLUMNS + STREAM_COLUMNS, selection, null, null) }.getOrNull()
            ?: resolver.query(uri, BASE_COLUMNS, selection, null, null)
            ?: return emptyList()
        val result = ArrayList<Found>(cursor.count)
        cursor.use { c ->
            val col = Columns(c)
            while (c.moveToNext()) {
                val track = c.getLong(col.track)
                val name = c.getString(col.name).orEmpty()
                val size = c.getLong(col.size)
                val t = Track(
                    uri = ContentUris.withAppendedId(uri, c.getLong(col.id)),
                    title = c.getString(col.title).orEmpty(),
                    artist = c.known(col.artist)?.let { strings.intern(it) },
                    durationMs = c.getLong(col.duration),
                    album = c.known(col.album)?.let { strings.intern(it) },
                    albumArtist = c.known(col.albumArtist)?.let { strings.intern(it) },
                    genre = c.known(col.genre)?.let { strings.intern(it) },
                    year = c.getInt(col.year),
                    trackNumber = (track % 1000).toInt(), // Android stores disc × 1000 + track
                    discNumber = (track / 1000).toInt(),
                    codec = strings.intern(codecOf(name)),
                    sampleRate = if (col.rate >= 0) c.getInt(col.rate) else 0,
                    bitsPerSample = if (col.bits >= 0) c.getInt(col.bits) else 0,
                    bitrate = c.getInt(col.bitrate),
                    sizeBytes = size,
                    addedSec = c.getLong(col.added),
                    modified = c.getLong(col.modified),
                    fileName = name,
                    folder = strings.intern(c.getString(col.path).orEmpty().trimEnd('/')),
                )
                result += Found(t, "$name|$size")
            }
        }
        return result
    }

    private class Columns(c: Cursor) {
        val id = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
        val title = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
        val artist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
        val album = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
        val albumArtist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ARTIST)
        val genre = c.getColumnIndexOrThrow(MediaStore.Audio.Media.GENRE)
        val year = c.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
        val track = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
        val duration = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
        val size = c.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
        val added = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
        val modified = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
        val name = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
        val path = c.getColumnIndexOrThrow(MediaStore.Audio.Media.RELATIVE_PATH)
        val bitrate = c.getColumnIndexOrThrow(MediaStore.Audio.Media.BITRATE)
        val rate = c.getColumnIndex(MediaStore.Audio.Media.SAMPLERATE)
        val bits = c.getColumnIndex(MediaStore.Audio.Media.BITS_PER_SAMPLE)
    }

    /** A text column, or null where it's empty or Android's "<unknown>". */
    private fun Cursor.known(index: Int): String? =
        getString(index)?.trim()?.takeUnless { it.isEmpty() || it == MediaStore.UNKNOWN_STRING }

    private fun HashMap<String, String>.intern(s: String): String = getOrPut(s) { s }

    /** A short format label from the file name, until the file itself is read. */
    fun codecOf(fileName: String): String = when (val e = fileName.substringAfterLast('.', "").lowercase()) {
        "mp3" -> "MP3"
        "m4a", "m4b", "mp4" -> "M4A"
        "aac" -> "AAC"
        "flac" -> "FLAC"
        "ogg", "oga" -> "Ogg"
        "opus" -> "Opus"
        "spx" -> "Speex"
        "wav" -> "WAV"
        "" -> "?"
        else -> e.uppercase()
    }

    private fun scanFolder(resolver: ContentResolver, tree: Uri): List<Found> {
        val result = ArrayList<Found>()
        val pending = ArrayDeque<String>()
        pending += runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull() ?: return result
        val projection = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED,
        )
        while (pending.isNotEmpty()) {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, pending.removeFirst())
            // A folder that was deleted or whose access was revoked is skipped.
            val cursor = runCatching { resolver.query(children, projection, null, null, null) }.getOrNull() ?: continue
            cursor.use { c ->
                while (c.moveToNext()) {
                    val documentId = c.getString(0)
                    val name = c.getString(1) ?: continue
                    if (c.getString(2) == Document.MIME_TYPE_DIR) {
                        pending += documentId
                        continue
                    }
                    val extension = name.substringAfterLast('.', "").lowercase()
                    if (extension !in PLAYABLE_EXTENSIONS) continue
                    val size = c.getLong(3)
                    val modifiedMs = c.getLong(4)
                    val track = Track(
                        uri = DocumentsContract.buildDocumentUriUsingTree(tree, documentId),
                        title = name.substringBeforeLast('.'),
                        artist = null,
                        durationMs = 0,
                        codec = codecOf(name),
                        sizeBytes = size,
                        addedSec = modifiedMs / 1000,
                        modified = modifiedMs,
                        fileName = name,
                        // Storage document ids look like "primary:Music/Mods/song.xm".
                        folder = documentId.substringAfter(':', "").substringBeforeLast('/', ""),
                    )
                    result += Found(track, "$name|$size")
                }
            }
        }
        return result
    }
}
