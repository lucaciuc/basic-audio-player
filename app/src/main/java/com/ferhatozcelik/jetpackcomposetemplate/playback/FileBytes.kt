package com.ferhatozcelik.jetpackcomposetemplate.playback

import android.content.ContentResolver
import android.net.Uri
import java.io.FileInputStream
import java.nio.ByteBuffer

/**
 * Opens [uri] and lets [block] read parts of it by offset. Returns null if the file can't be
 * opened or read. Blocking.
 */
fun <T> ContentResolver.readBytes(uri: Uri, block: (ByteSource) -> T): T? = runCatching {
    openFileDescriptor(uri, "r")?.use { pfd ->
        FileInputStream(pfd.fileDescriptor).channel.use { channel ->
            block(
                ByteSource { offset, length ->
                    val buffer = ByteBuffer.allocate(length)
                    while (buffer.hasRemaining() && channel.read(buffer, offset + buffer.position()) > 0) Unit
                    buffer.array().copyOf(buffer.position())
                },
            )
        }
    }
}.getOrNull()
