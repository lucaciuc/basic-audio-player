package com.ferhatozcelik.jetpackcomposetemplate.library.tags.write

import android.system.Os
import com.ferhatozcelik.jetpackcomposetemplate.playback.ByteSource
import java.io.FileDescriptor

/** A file to read and write by offset. Android's version is [FdFileIO]; tests use memory. */
interface FileIO {
    fun size(): Long
    fun read(offset: Long, length: Int): ByteArray
    fun write(offset: Long, bytes: ByteArray)
    fun truncate(size: Long)
}

fun FileIO.asSource() = ByteSource { offset, length ->
    if (offset < 0 || length <= 0 || offset >= size()) ByteArray(0) else read(offset, length)
}

/** An open file descriptor, read and written with pread/pwrite (the file position is never used). */
class FdFileIO(private val fd: FileDescriptor) : FileIO {
    override fun size(): Long = Os.fstat(fd).st_size

    override fun read(offset: Long, length: Int): ByteArray {
        val buffer = ByteArray(length)
        var done = 0
        while (done < length) {
            val n = Os.pread(fd, buffer, done, length - done, offset + done)
            if (n <= 0) break
            done += n
        }
        return if (done == length) buffer else buffer.copyOf(done)
    }

    override fun write(offset: Long, bytes: ByteArray) {
        var done = 0
        while (done < bytes.size) done += Os.pwrite(fd, bytes, done, bytes.size - done, offset + done)
    }

    override fun truncate(size: Long) = Os.ftruncate(fd, size)
}
