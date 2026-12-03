package com.ferhatozcelik.jetpackcomposetemplate.playback

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import java.io.IOException
import kotlin.math.min

/**
 * Plays a file through a native decoder by presenting the decoded audio as a WAV file:
 * a header followed by raw samples. ExoPlayer then handles it like any WAV, with its own
 * buffering, seeking (which reopens this source at a byte position) and gapless playback.
 */
@OptIn(UnstableApi::class)
class DecodedWavDataSource(context: Context, private val kind: DecoderKind) : BaseDataSource(/* isNetwork = */ false) {

    private val resolver = context.contentResolver
    private var uri: Uri? = null
    private var decoder: NativeDecoder? = null
    private var header = ByteArray(0)
    private var position = 0L
    private var bytesRemaining = 0L
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        transferInitializing(dataSpec)
        val decoder = resolver.openFileDescriptor(dataSpec.uri, "r")?.use { NativeDecoder.open(kind, it.fd) }
            ?: throw DataSourceException(
                IOException("This file couldn't be opened by the ${kind.name.lowercase()} decoder"),
                PlaybackException.ERROR_CODE_DECODING_FAILED,
            )
        this.decoder = decoder
        header = WavHeader.build(decoder.sampleRate, decoder.channels, decoder.bitsPerSample, decoder.isFloat, decoder.totalFrames)
        val total = header.size + decoder.totalFrames * decoder.frameBytes

        position = dataSpec.position
        if (position > total) throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        if (position > header.size) {
            val audioBytes = position - header.size
            decoder.seek(audioBytes / decoder.frameBytes)
            // ExoPlayer seeks to whole frames, so this is normally nothing.
            skipDecoded((audioBytes % decoder.frameBytes).toInt())
        }
        bytesRemaining = total - position
        if (dataSpec.length != C.LENGTH_UNSET.toLong()) bytesRemaining = min(bytesRemaining, dataSpec.length)

        opened = true
        transferStarted(dataSpec)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val decoder = decoder ?: throw IOException("Not open")
        val wanted = min(length.toLong(), bytesRemaining).toInt()
        val count = if (position < header.size) {
            val n = min(wanted, header.size - position.toInt())
            System.arraycopy(header, position.toInt(), buffer, offset, n)
            n
        } else {
            val n = decoder.read(buffer, offset, wanted)
            when {
                n < 0 -> throw DataSourceException(
                    IOException("Decoding failed"),
                    PlaybackException.ERROR_CODE_DECODING_FAILED,
                )
                // The decoder ran out a little before the length it announced: pad with silence.
                n == 0 -> {
                    buffer.fill(0, offset, offset + wanted)
                    wanted
                }
                else -> n
            }
        }
        position += count
        bytesRemaining -= count
        bytesTransferred(count)
        return count
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        uri = null
        decoder?.close()
        decoder = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    private fun skipDecoded(bytes: Int) {
        if (bytes <= 0) return
        val scratch = ByteArray(bytes)
        var done = 0
        while (done < bytes) {
            val n = decoder!!.read(scratch, done, bytes - done)
            if (n <= 0) break
            done += n
        }
    }
}
