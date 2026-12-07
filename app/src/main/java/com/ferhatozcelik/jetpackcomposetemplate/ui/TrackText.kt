package com.ferhatozcelik.jetpackcomposetemplate.ui

import android.content.Context
import android.text.format.Formatter
import com.ferhatozcelik.jetpackcomposetemplate.R
import com.ferhatozcelik.jetpackcomposetemplate.library.SortKey
import com.ferhatozcelik.jetpackcomposetemplate.library.Track
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Song details as short text: "FLAC · 24-bit · 96 kHz", "320 kbps", the line under a song's title. */
object TrackText {

    fun rate(hz: Int): String =
        if (hz % 1000 == 0) "${hz / 1000} kHz" else String.format(Locale.getDefault(), "%.1f kHz", hz / 1000.0)

    fun bitrate(bps: Int): String = String.format(Locale.getDefault(), "%,d kbps", (bps + 500) / 1000)

    fun bits(bits: Int): String = "$bits-bit"

    /** Format, then bit depth and rate for lossless files, or the bitrate for lossy ones. */
    fun quality(t: Track): String? {
        val parts = listOfNotNull(
            t.codec,
            t.bitsPerSample.takeIf { it > 0 }?.let(::bits),
            t.sampleRate.takeIf { it > 0 }?.let(::rate),
            t.bitrate.takeIf { it > 0 && t.bitsPerSample == 0 }?.let(::bitrate),
        )
        return parts.joinToString(" · ").ifEmpty { null }
    }

    fun size(context: Context, bytes: Long): String = Formatter.formatShortFileSize(context, bytes)

    fun date(seconds: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(seconds * 1000))

    fun channels(context: Context, n: Int): String = when (n) {
        1 -> context.getString(R.string.channels_mono)
        2 -> context.getString(R.string.channels_stereo)
        else -> context.getString(R.string.channels_n, n)
    }

    /** The line under a song's title: the artist, and the value the list is sorted by. */
    fun detail(context: Context, t: Track, key: SortKey, unknownArtist: String): String {
        val artist = t.artist ?: unknownArtist
        val extra = when (key) {
            SortKey.TITLE, SortKey.DURATION -> null
            SortKey.ARTIST, SortKey.ALBUM -> t.album
            SortKey.YEAR -> t.year.takeIf { it > 0 }?.toString()
            SortKey.GENRE -> t.genre
            SortKey.DATE_ADDED -> t.addedSec.takeIf { it > 0 }?.let(::date)
            SortKey.FILE_NAME -> return t.fileName.ifEmpty { artist }
            SortKey.FOLDER -> return listOf(t.folder, t.fileName).filter { it.isNotEmpty() }.joinToString("/").ifEmpty { artist }
            SortKey.FORMAT, SortKey.QUALITY -> quality(t)
            SortKey.BITRATE -> t.bitrate.takeIf { it > 0 }?.let(::bitrate)
            SortKey.SIZE -> t.sizeBytes.takeIf { it > 0 }?.let { size(context, it) }
        }
        return if (extra == null) artist else "$artist · $extra"
    }
}
