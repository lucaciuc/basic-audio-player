package com.ferhatozcelik.jetpackcomposetemplate.playback

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.ferhatozcelik.jetpackcomposetemplate.library.Track
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Owns the player and keeps music going with the app closed. The activity runs in the same
 * process and uses the player directly through [LocalBinder], with no messaging in between.
 *
 * It is a foreground service only while music plays. When paused, the notification stays
 * (so playback can resume from it) but the service no longer holds the foreground; swiping
 * the notification away stops it.
 */
class PlaybackService : Service() {

    inner class LocalBinder : Binder() {
        val service: PlaybackService get() = this@PlaybackService
    }

    lateinit var player: ExoPlayer
        private set

    private lateinit var controls: SystemMediaControls
    private lateinit var offload: ScreenOffOffload
    private var started = false
    private var foreground = false
    private lateinit var tagReader: ExecutorService
    private val main = Handler(Looper.getMainLooper())
    private val tagsChecked = HashSet<String>() // Queue entries whose file tags were already read

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            controls.update()
            updateForeground()
            if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) readFileTags()
        }
    }

    override fun onCreate() {
        super.onCreate()
        warmDecoderCache()
        tagReader = Executors.newSingleThreadExecutor()
        player = buildPlayer(this)
        offload = ScreenOffOffload(this, player).also { it.register() }
        controls = SystemMediaControls(
            this, player,
            beforeSeek = offload::disableForSeek,
            stopIntent = Intent(this, PlaybackService::class.java).setAction(ACTION_STOP),
        )
        player.addListener(listener)
        player.addAnalyticsListener(OutputMonitor(this, player))
    }

    override fun onBind(intent: Intent): IBinder = LocalBinder()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) stop()
        return START_NOT_STICKY
    }

    /** Plays [tracks] from [index], replacing the queue only if it holds different tracks. */
    fun play(tracks: List<Track>, index: Int) {
        if (index !in tracks.indices) return
        if (hasQueue(tracks)) {
            player.seekTo(index, 0L)
        } else {
            tagsChecked.clear() // The new queue entries start without the tags read before
            player.setMediaItems(tracks.map { it.toMediaItem() }, index, 0L)
        }
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        player.play()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Swiping the app away keeps the music going, but nothing else.
        if (!player.playWhenReady) stop()
    }

    override fun onDestroy() {
        player.removeListener(listener)
        tagReader.shutdownNow()
        offload.unregister()
        controls.release()
        player.release()
        super.onDestroy()
    }

    private fun stop() {
        player.stop()
        player.clearMediaItems()
        controls.hide()
        stopForeground(STOP_FOREGROUND_REMOVE)
        foreground = false
        started = false
        stopSelf()
    }

    private fun updateForeground() {
        val active = player.playWhenReady &&
            (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING)
        if (active && !foreground) {
            // Started (not only bound), so the service outlives the activity.
            if (!started) {
                startService(Intent(this, PlaybackService::class.java))
                started = true
            }
            try {
                startForeground(SystemMediaControls.NOTIFICATION_ID, controls.notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
                foreground = true
            } catch (e: ForegroundServiceStartNotAllowedException) {
                // Resumed from the background in a way Android doesn't exempt; it still plays.
                Log.w(TAG, "Couldn't enter the foreground", e)
            }
        } else if (!active && foreground) {
            stopForeground(STOP_FOREGROUND_DETACH)
            foreground = false
        }
    }

    /**
     * FLAC reaches ExoPlayer already decoded, so it can't see the file's tags and cover art.
     * They are read here when a song starts and put into its queue entry, which updates the
     * player card and the notification without interrupting playback. Other formats return
     * nothing after one small read and are left as they are.
     */
    private fun readFileTags() {
        val item = player.currentMediaItem ?: return
        val uri = item.localConfiguration?.uri ?: return
        if (!tagsChecked.add(item.mediaId)) return
        tagReader.execute {
            val tags = contentResolver.readBytes(uri, FlacTags::read) ?: return@execute
            main.post { applyTags(item.mediaId, tags) }
        }
    }

    private fun applyTags(mediaId: String, tags: FlacTags.Tags) {
        val index = (0 until player.mediaItemCount).firstOrNull { player.getMediaItemAt(it).mediaId == mediaId } ?: return
        val item = player.getMediaItemAt(index)
        val metadata = item.mediaMetadata.buildUpon().apply {
            tags.title?.let { setTitle(it) }
            tags.artist?.let { setArtist(it) }
            tags.album?.let { setAlbumTitle(it) }
            tags.picture?.let { setArtworkData(it, MediaMetadata.PICTURE_TYPE_FRONT_COVER) }
        }.build()
        player.replaceMediaItem(index, item.buildUpon().setMediaMetadata(metadata).build())
    }

    private fun hasQueue(tracks: List<Track>): Boolean =
        player.mediaItemCount == tracks.size &&
            tracks.indices.all { player.getMediaItemAt(it).mediaId == tracks[it].id }

    private fun Track.toMediaItem() = MediaItem.Builder()
        .setMediaId(id)
        .setUri(uri)
        // Shown until the player has read the file's own tags; the only ones for formats
        // without tags, such as tracker modules.
        .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist(artist).build())
        .build()

    private companion object {
        const val TAG = "PlaybackService"
        const val ACTION_STOP = "com.ferhatozcelik.jetpackcomposetemplate.STOP"
    }
}
