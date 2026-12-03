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
import java.util.concurrent.ConcurrentHashMap

/**
 * Sends each file either straight to ExoPlayer (most music) or through a native decoder
 * (FLAC, tracker modules, Speex). The choice is made from the file's first bytes once per
 * file and remembered, since ExoPlayer reopens a file on every seek.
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

/** Which native decoder each file played so far went to, for the info screen. Thread-safe. */
object NativeRoutes {
    internal val cache = ConcurrentHashMap<Uri, Int>()

    /** The decoder [uri] was sent to, or null for ExoPlayer's own path (or not played yet). */
    fun kindOf(uri: Uri): DecoderKind? = cache[uri]?.let { id -> DecoderKind.entries.firstOrNull { it.id == id } }
}

/** Looks at a file once and remembers which decoder it needs. Thread-safe. */
private class FormatRouter(context: Context) {
    private val resolver = context.contentResolver

    fun kindOf(uri: Uri): DecoderKind? {
        val id = NativeRoutes.cache.getOrPut(uri) { detect(uri)?.id ?: 0 }
        return DecoderKind.entries.firstOrNull { it.id == id }
    }

    // An unreadable file is left to ExoPlayer, which reports the error.
    private fun detect(uri: Uri): DecoderKind? =
        resolver.readBytes(uri) { source -> FormatSniffer.detect(source, displayName(uri)) }

    private fun displayName(uri: Uri): String? = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment
}
