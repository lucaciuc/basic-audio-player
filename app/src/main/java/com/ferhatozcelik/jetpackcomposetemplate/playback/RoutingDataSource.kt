package com.ferhatozcelik.jetpackcomposetemplate.playback

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap

/**
 * Sends each file either straight to ExoPlayer (most music) or through a native decoder
 * (tracker modules, Speex, FLAC beyond 24-bit/192 kHz). The choice is made from the file's
 * first bytes once per file and remembered, since ExoPlayer reopens a file on every seek.
 */
@OptIn(UnstableApi::class)
class RoutingDataSourceFactory(context: Context) : DataSource.Factory {
    private val appContext = context.applicationContext
    private val defaultFactory = DefaultDataSource.Factory(appContext)
    private val router = FormatRouter(appContext)

    override fun createDataSource(): DataSource =
        RoutingDataSource(appContext, router, defaultFactory.createDataSource())
}

@OptIn(UnstableApi::class)
private class RoutingDataSource(
    private val context: Context,
    private val router: FormatRouter,
    private val passthrough: DataSource,
) : DataSource {

    private val listeners = mutableListOf<TransferListener>()
    private var current: DataSource? = null

    override fun addTransferListener(transferListener: TransferListener) {
        passthrough.addTransferListener(transferListener)
        listeners += transferListener
    }

    override fun open(dataSpec: DataSpec): Long {
        val kind = router.kindOf(dataSpec.uri)
        val source = if (kind == null) {
            passthrough
        } else {
            DecodedWavDataSource(context, kind).also { decoded -> listeners.forEach(decoded::addTransferListener) }
        }
        current = source
        return source.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = current!!.read(buffer, offset, length)

    override fun getUri(): Uri? = current?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = current?.responseHeaders ?: emptyMap()

    override fun close() {
        try {
            current?.close()
        } finally {
            current = null
        }
    }
}

/** Looks at a file once and remembers which decoder it needs. Thread-safe. */
private class FormatRouter(context: Context) {
    private val resolver = context.contentResolver
    private val cache = ConcurrentHashMap<Uri, Int>()

    fun kindOf(uri: Uri): DecoderKind? {
        val id = cache.getOrPut(uri) { detect(uri)?.id ?: 0 }
        return DecoderKind.entries.firstOrNull { it.id == id }
    }

    private fun detect(uri: Uri): DecoderKind? = runCatching {
        resolver.openFileDescriptor(uri, "r")?.use { pfd ->
            FileInputStream(pfd.fileDescriptor).channel.use { channel ->
                val source = ByteSource { offset, length ->
                    val buffer = ByteBuffer.allocate(length)
                    while (buffer.hasRemaining() && channel.read(buffer, offset + buffer.position()) > 0) Unit
                    buffer.array().copyOf(buffer.position())
                }
                FormatSniffer.detect(source, displayName(uri))
            }
        }
    }.getOrNull() // An unreadable file is left to ExoPlayer, which reports the error.

    private fun displayName(uri: Uri): String? = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment
}
