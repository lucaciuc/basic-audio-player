package com.ferhatozcelik.jetpackcomposetemplate.library

import android.content.Context
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.write.FdFileIO
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.write.FileIO
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.write.TagChanges
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.write.TagWriter
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile

/**
 * Writes a song's edits into its file: copies the file to the app's cache first, hands both to
 * [TagWriter] (which checks its work and puts the copy back if anything is off), then deletes
 * the copy. Needs write access to the file: for Android's indexed files the caller asks the
 * user first (MediaStore.createWriteRequest). Blocking.
 */
object FileTagWriter {

    fun write(context: Context, track: Track, changes: TagChanges): TagWriter.Result {
        if (!TagWriter.supports(track.fileName)) return TagWriter.Result.UNSUPPORTED
        val backupFile = File(context.cacheDir, "tag-write.backup")
        return try {
            context.contentResolver.openFileDescriptor(track.uri, "rw")?.use { pfd ->
                val file = FdFileIO(pfd.fileDescriptor)
                FileOutputStream(backupFile).use { out ->
                    var at = 0L
                    val size = file.size()
                    while (at < size) {
                        val chunk = file.read(at, minOf(1L shl 20, size - at).toInt())
                        if (chunk.isEmpty()) throw IllegalStateException("file ended early")
                        out.write(chunk)
                        at += chunk.size
                    }
                    out.fd.sync()
                }
                RandomAccessFile(backupFile, "r").use { raf -> TagWriter.write(file, ReadOnlyFile(raf), track.fileName, changes) }
            } ?: TagWriter.Result.FAILED
        } catch (e: SecurityException) {
            TagWriter.Result.NO_ACCESS
        } catch (e: Exception) {
            TagWriter.Result.FAILED
        } finally {
            backupFile.delete()
        }
    }

    /** The edited fields of [edit], as changes to write. */
    fun changesOf(edit: SongEdit) = TagChanges(
        edit.title, edit.artist, edit.album, edit.albumArtist, edit.genre, edit.year, edit.track, edit.disc,
    )

    private class ReadOnlyFile(private val raf: RandomAccessFile) : FileIO {
        override fun size() = raf.length()

        override fun read(offset: Long, length: Int): ByteArray {
            val buffer = ByteArray(length)
            raf.seek(offset)
            var done = 0
            while (done < length) {
                val n = raf.read(buffer, done, length - done)
                if (n <= 0) break
                done += n
            }
            return if (done == length) buffer else buffer.copyOf(done)
        }

        override fun write(offset: Long, bytes: ByteArray) = throw UnsupportedOperationException()
        override fun truncate(size: Long) = throw UnsupportedOperationException()
    }
}
