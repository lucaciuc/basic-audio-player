package com.ferhatozcelik.jetpackcomposetemplate.playback

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Header of the WAV stream that wraps a native decoder's output, so ExoPlayer plays it with
 * its own WAV reader. It is always RF64 (WAV with 64-bit sizes), since an hour of 32-bit,
 * 768 kHz stereo is far past the 4 GB a plain WAV header can describe.
 */
object WavHeader {

    const val SIZE = 80

    private const val FORMAT_PCM = 1
    private const val FORMAT_FLOAT = 3

    fun build(sampleRate: Int, channels: Int, bitsPerSample: Int, isFloat: Boolean, frames: Long): ByteArray {
        val blockAlign = channels * bitsPerSample / 8
        val dataSize = frames * blockAlign
        val buffer = ByteBuffer.allocate(SIZE).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("RF64".toByteArray()).putInt(-1).put("WAVE".toByteArray())
        // ds64: the real sizes. The 32-bit fields elsewhere hold 0xFFFFFFFF.
        buffer.put("ds64".toByteArray()).putInt(28)
            .putLong(SIZE - 8 + dataSize) // Size of everything after the first 8 bytes
            .putLong(dataSize)
            .putLong(frames)
            .putInt(0) // No table of other chunk sizes
        buffer.put("fmt ".toByteArray()).putInt(16)
            .putShort((if (isFloat) FORMAT_FLOAT else FORMAT_PCM).toShort())
            .putShort(channels.toShort())
            .putInt(sampleRate)
            .putInt(sampleRate * blockAlign)
            .putShort(blockAlign.toShort())
            .putShort(bitsPerSample.toShort())
        buffer.put("data".toByteArray()).putInt(-1)
        return buffer.array()
    }
}
