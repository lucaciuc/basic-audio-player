package com.ferhatozcelik.jetpackcomposetemplate.playback

import java.io.Closeable

/** One open file in a native decoder (see app/src/main/cpp). Not thread-safe. */
class NativeDecoder private constructor(private var handle: Long) : Closeable {

    val sampleRate: Int
    val channels: Int
    val bitsPerSample: Int
    val isFloat: Boolean
    val totalFrames: Long = nativeTotalFrames(handle)

    init {
        val format = nativeFormat(handle)
        sampleRate = format[0]
        channels = format[1]
        bitsPerSample = format[2]
        isFloat = format[3] != 0
    }

    val frameBytes: Int get() = channels * bitsPerSample / 8

    fun seek(frame: Long): Boolean = nativeSeek(handle, frame)

    /** Decoded bytes copied into [buffer]: the count, 0 at the end, -1 on a decoding error. */
    fun read(buffer: ByteArray, offset: Int, length: Int): Int = nativeRead(handle, buffer, offset, length)

    override fun close() {
        if (handle != 0L) {
            nativeClose(handle)
            handle = 0L
        }
    }

    companion object {
        init {
            System.loadLibrary("bapdecoders")
        }

        /** Opens the file behind [fd] (the decoder keeps its own copy). Null if it can't be decoded. */
        fun open(kind: DecoderKind, fd: Int): NativeDecoder? {
            val handle = nativeOpen(kind.id, fd)
            return if (handle == 0L) null else NativeDecoder(handle)
        }

        @JvmStatic private external fun nativeOpen(kind: Int, fd: Int): Long
        @JvmStatic private external fun nativeFormat(handle: Long): IntArray
        @JvmStatic private external fun nativeTotalFrames(handle: Long): Long
        @JvmStatic private external fun nativeSeek(handle: Long, frame: Long): Boolean
        @JvmStatic private external fun nativeRead(handle: Long, buffer: ByteArray, offset: Int, length: Int): Int
        @JvmStatic private external fun nativeClose(handle: Long)
    }
}
