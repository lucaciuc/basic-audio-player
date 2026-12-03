package com.ferhatozcelik.jetpackcomposetemplate.repeat

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata

/**
 * Turns entries into the player's queue items. A part becomes ExoPlayer clipping, which cuts
 * the audio at the exact sample, so parts follow each other without gaps.
 *
 * Each item's media id is "entry/copy" (see [QueuePlan]), so the queue editor can tell which
 * entry is playing even when the same song appears several times.
 */
object QueueItems {

    /** One item per play: an entry played 3 times is 3 items in a row (see [QueuePlan]). */
    fun build(entries: List<Entry>): List<MediaItem> =
        entries.flatMapIndexed { i, entry -> List(entry.times) { copy -> itemFor(entry, "$i/$copy") } }

    /** The entry an item plays, from its media id; -1 if it isn't one of ours. */
    fun entryIndexOf(item: MediaItem?): Int = item?.mediaId?.substringBefore('/')?.toIntOrNull() ?: -1

    /** Where the item starts in its file, in milliseconds. */
    fun clipStartMs(item: MediaItem?): Long = item?.clippingConfiguration?.startPositionMs ?: 0L

    fun itemFor(entry: Entry, mediaId: String): MediaItem {
        val builder = MediaItem.Builder()
            .setMediaId(mediaId)
            .setUri(Uri.parse(entry.uri))
            // Shown until the player has read the file's own tags; the only ones for formats
            // without tags, such as tracker modules.
            .setMediaMetadata(MediaMetadata.Builder().setTitle(entry.title).setArtist(entry.artist).build())
        entry.part?.let { builder.setClippingConfiguration(clipping(it)) }
        return builder.build()
    }

    fun clipping(part: Part): MediaItem.ClippingConfiguration =
        MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(part.startMs)
            .apply { part.endMs?.let { setEndPositionMs(it) } }
            .build()
}
