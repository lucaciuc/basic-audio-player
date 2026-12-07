package com.ferhatozcelik.jetpackcomposetemplate.playback

import android.content.ContentResolver
import android.net.Uri
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * Opens [uri] and lets [block] read parts of it by offset. Returns null if the file can't be
 * opened or read. Blocking.
 */
fun <T> ContentResolver.readBytes(uri: Uri, block: (ByteSource) -> T): T? = runCatching {
    openFileDescriptor(uri, "r")?.use { pfd ->
        FileInputStream(pfd.fileDescriptor).channel.use { channel -> block(channel.byteSource()) }
    }
}.getOrNull()

/** Reads parts of an open file by offset, without moving its position. */
fun FileChannel.byteSource() = ByteSource { offset, length ->
    if (offset < 0 || length <= 0) return@ByteSource ByteArray(0)
    val buffer = ByteBuffer.allocate(length)
    while (buffer.hasRemaining() && read(buffer, offset + buffer.position()) > 0) Unit
    buffer.array().copyOf(buffer.position())
}
