package com.ferhatozcelik.jetpackcomposetemplate.playback

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.ferhatozcelik.jetpackcomposetemplate.Features
import com.ferhatozcelik.jetpackcomposetemplate.library.SongEdits
import com.ferhatozcelik.jetpackcomposetemplate.library.Track
import com.ferhatozcelik.jetpackcomposetemplate.repeat.AbLoop
import com.ferhatozcelik.jetpackcomposetemplate.repeat.Entry
import com.ferhatozcelik.jetpackcomposetemplate.repeat.QueueItems
import com.ferhatozcelik.jetpackcomposetemplate.repeat.QueuePlan
import com.ferhatozcelik.jetpackcomposetemplate.repeat.RepeatController
import com.ferhatozcelik.jetpackcomposetemplate.repeat.RepeatPolicy
import com.ferhatozcelik.jetpackcomposetemplate.R
import com.ferhatozcelik.jetpackcomposetemplate.volume.AppVolume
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

    /** Repeat and shuffle settings, applied to the player. */
    lateinit var repeat: RepeatController
        private set

    lateinit var abLoop: AbLoop
        private set

    /** The app's own volume per output device; null when [Features.VOLUME] is off. */
    var appVolume: AppVolume? = null
        private set

    /** What the queue plays, entry by entry (an entry played twice is two queue items). */
    var queue: List<Entry> = emptyList()
        private set

    private lateinit var controls: SystemMediaControls
    private lateinit var offload: ScreenOffOffload
    private var started = false
    private var foreground = false
    private lateinit var tagReader: ExecutorService
    private val main = Handler(Looper.getMainLooper())
    private val tagsChecked = HashSet<String>() // Files whose tags were already read for this queue

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            controls.update()
            updateForeground()
            if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) readFileTags()
            if (events.contains(Player.EVENT_IS_PLAYING_CHANGED) && player.isPlaying) appVolume?.refresh()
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
            buttons = if (Features.NOTIFICATION_REPEAT) listOf(repeatButton()) else emptyList(),
        )
        player.addListener(listener)
        player.addAnalyticsListener(OutputMonitor(this, player))
        repeat = RepeatController(this, player)
        if (Features.NOTIFICATION_REPEAT) {
            var shown = repeat.policy.mode
            repeat.addListener {
                // The repeat button in the notification follows changes made in the app.
                if (repeat.policy.mode != shown && controls.hasMedia) {
                    shown = repeat.policy.mode
                    controls.update()
                }
            }
        }
        abLoop = AbLoop(player, repeat)
        if (Features.VOLUME) appVolume = AppVolume(this, player)
    }

    override fun onBind(intent: Intent): IBinder = LocalBinder()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) stop()
        return START_NOT_STICKY
    }

    /** Plays [tracks] from [index]. */
    @JvmName("playTracks") // Same JVM signature as the entry version otherwise
    fun play(tracks: List<Track>, index: Int) = play(tracks.map { it.toEntry() }, index)

    /**
     * Plays [entries] from entry [entryIndex]. If they are what the queue already holds,
     * only jumps there, so the player keeps what it has buffered.
     */
    fun play(entries: List<Entry>, entryIndex: Int) {
        if (entryIndex !in entries.indices) return
        val item = QueuePlan.firstItemOf(entries, entryIndex)
        if (entries == queue && player.mediaItemCount > item) {
            abLoop.cancel()
            player.seekTo(item, 0L)
        } else {
            abLoop.forget()
            queue = entries
            tagsChecked.clear() // The new queue items start without the tags read before
            player.setMediaItems(QueueItems.build(entries), item, 0L)
        }
        repeat.restart()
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
        appVolume?.release()
        controls.release()
        player.release()
        super.onDestroy()
    }

    private fun stop() {
        abLoop.forget()
        player.stop()
        player.clearMediaItems()
        queue = emptyList()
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
        val uri = player.currentMediaItem?.localConfiguration?.uri ?: return
        if (!tagsChecked.add(uri.toString())) return
        tagReader.execute {
            val tags = contentResolver.readBytes(uri, FlacTags::read) ?: return@execute
            main.post { applyTags(uri, tags) }
        }
    }

    /**
     * Puts the tags into every queue item that plays this file (a song can be there often).
     * Fields the listener edited in the app keep the edit.
     */
    private fun applyTags(uri: Uri, tags: FlacTags.Tags) {
        val edit = if (Features.EDIT_TAGS) SongEdits.get(this, uri.toString()) else null
        for (index in 0 until player.mediaItemCount) {
            val item = player.getMediaItemAt(index)
            if (item.localConfiguration?.uri != uri) continue
            val metadata = item.mediaMetadata.buildUpon().apply {
                if (edit?.title == null) tags.title?.let { setTitle(it) }
                if (edit?.artist == null) tags.artist?.let { setArtist(it) }
                if (edit?.album == null) tags.album?.let { setAlbumTitle(it) }
                tags.picture?.let { setArtworkData(it, MediaMetadata.PICTURE_TYPE_FRONT_COVER) }
            }.build()
            player.replaceMediaItem(index, item.buildUpon().setMediaMetadata(metadata).build())
        }
    }

    /** Repeat in the notification and on the lock screen: off, then the whole queue, then each song. */
    private fun repeatButton() = SessionButton(
        action = ACTION_REPEAT,
        label = {
            getString(
                when (repeat.policy.mode) {
                    RepeatPolicy.Mode.OFF -> R.string.repeat_off
                    RepeatPolicy.Mode.ALL -> R.string.repeat_all
                    RepeatPolicy.Mode.ONE -> R.string.repeat_one
                },
            )
        },
        icon = {
            when (repeat.policy.mode) {
                RepeatPolicy.Mode.OFF -> R.drawable.ic_repeat_off
                RepeatPolicy.Mode.ALL -> R.drawable.ic_repeat
                RepeatPolicy.Mode.ONE -> R.drawable.ic_repeat_one
            }
        },
        onPress = { repeat.cycle() },
    )

    private companion object {
        const val ACTION_REPEAT = "repeat"
        const val TAG = "PlaybackService"
        const val ACTION_STOP = "com.ferhatozcelik.jetpackcomposetemplate.STOP"
    }
}
