package com.ferhatozcelik.jetpackcomposetemplate.library

import android.content.Context
import android.util.AtomicFile
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.FileInfo
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/**
 * What the app read from files itself, kept so each file is read once: by URI, with the
 * file's size and modification time to notice when it changes. A small binary file in the
 * app's private storage, read when the library loads and written after a scan.
 */
object TagCache {

    class Item(val size: Long, val modified: Long, val info: FileInfo) {
        fun matches(t: Track) = size == t.sizeBytes && modified == t.modified
    }

    private const val FILE = "tags.cache"
    private const val MAGIC = 0x42415054 // "BAPT"
    private const val VERSION = 1
    private const val MAX_TEXT = 2000

    /** Blocking. An unreadable or outdated file gives an empty cache: everything is read again. */
    @Synchronized
    fun load(context: Context): HashMap<String, Item> {
        val result = HashMap<String, Item>()
        runCatching {
            DataInputStream(BufferedInputStream(AtomicFile(file(context)).openRead())).use { input ->
                if (input.readInt() != MAGIC || input.readInt() != VERSION) return result
                repeat(input.readInt()) {
                    val uri = input.readUTF()
                    result[uri] = Item(input.readLong(), input.readLong(), readInfo(input))
                }
            }
        }
        return result
    }

    /** Writes the items whose URI is in [keep] (the files still in the library). Blocking. */
    @Synchronized
    fun save(context: Context, items: Map<String, Item>, keep: Set<String>) {
        val file = AtomicFile(file(context))
        val stream = runCatching { file.startWrite() }.getOrNull() ?: return
        try {
            val out = DataOutputStream(BufferedOutputStream(stream))
            val kept = items.filterKeys { it in keep }
            out.writeInt(MAGIC)
            out.writeInt(VERSION)
            out.writeInt(kept.size)
            for ((uri, item) in kept) {
                out.writeUTF(uri)
                out.writeLong(item.size)
                out.writeLong(item.modified)
                writeInfo(out, item.info)
            }
            out.flush()
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
        }
    }

    private fun file(context: Context) = File(context.filesDir, FILE)

    private fun writeInfo(out: DataOutputStream, i: FileInfo) {
        for (text in listOf(i.title, i.artist, i.album, i.albumArtist, i.genre, i.codec)) {
            out.writeBoolean(text != null)
            if (text != null) out.writeUTF(text.take(MAX_TEXT))
        }
        for (number in intArrayOf(i.year, i.track, i.disc, i.sampleRate, i.bitsPerSample, i.channels, i.bitrate)) out.writeInt(number)
        out.writeLong(i.durationMs)
    }

    private fun readInfo(input: DataInputStream): FileInfo {
        val text = List(6) { if (input.readBoolean()) input.readUTF() else null }
        val n = IntArray(7) { input.readInt() }
        return FileInfo(
            title = text[0], artist = text[1], album = text[2], albumArtist = text[3], genre = text[4], codec = text[5],
            year = n[0], track = n[1], disc = n[2], sampleRate = n[3], bitsPerSample = n[4], channels = n[5], bitrate = n[6],
            durationMs = input.readLong(),
        )
    }
}
