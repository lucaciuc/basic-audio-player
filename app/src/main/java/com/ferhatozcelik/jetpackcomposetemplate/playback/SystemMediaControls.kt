package com.ferhatozcelik.jetpackcomposetemplate.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import com.ferhatozcelik.jetpackcomposetemplate.R
import com.ferhatozcelik.jetpackcomposetemplate.ui.Artwork
import com.ferhatozcelik.jetpackcomposetemplate.ui.MainActivity
import java.util.concurrent.Executors

/**
 * A button of the app's own in the system media controls, after previous, play and next.
 * [label] and [icon] are read each time the controls are updated, so they can show a state.
 */
class SessionButton(val action: String, val label: () -> String, val icon: () -> Int, val onPress: () -> Unit)

/**
 * The system's media controls: the notification, the lock screen and Bluetooth or headset
 * buttons. Built directly on Android's MediaSession, which is all a single-process player
 * needs. The session's state is only updated when something changes (play, pause, seek,
 * track); the system works out the moving position on its own.
 */
@OptIn(UnstableApi::class)
class SystemMediaControls(
    private val service: Service,
    private val player: Player,
    private val beforeSeek: () -> Unit,
    stopIntent: Intent,
    private val buttons: List<SessionButton> = emptyList(),
) {
    private val notifications = service.getSystemService(NotificationManager::class.java)
    private val session = MediaSession(service, "BasicAudioPlayer")
    private val main = Handler(Looper.getMainLooper())
    private val artExecutor = Executors.newSingleThreadExecutor()
    private var artBytes: ByteArray? = null
    private var artwork: Bitmap? = null
    private var metadataKey: List<Any?>? = null

    private val openApp = PendingIntent.getActivity(
        service, 0,
        Intent(service, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
        PendingIntent.FLAG_IMMUTABLE,
    )
    private val stop = PendingIntent.getService(service, 1, stopIntent, PendingIntent.FLAG_IMMUTABLE)

    init {
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, service.getString(R.string.channel_playback), NotificationManager.IMPORTANCE_LOW)
                .apply { setShowBadge(false) },
        )
        session.setSessionActivity(openApp)
        session.setCallback(object : MediaSession.Callback() {
            override fun onPlay() {
                Util.handlePlayButtonAction(player)
            }

            override fun onPause() = player.pause()

            override fun onSkipToNext() {
                beforeSeek()
                player.seekToNext()
            }

            override fun onSkipToPrevious() {
                beforeSeek()
                player.seekToPrevious()
            }

            override fun onSeekTo(pos: Long) {
                beforeSeek()
                player.seekTo(pos)
            }

            override fun onStop() {
                stop.send()
            }

            override fun onCustomAction(action: String, extras: Bundle?) {
                buttons.firstOrNull { it.action == action }?.onPress?.invoke()
                update()
            }
        })
    }

    val hasMedia: Boolean get() = player.currentMediaItem != null

    /** Brings the session and notification up to date with the player. */
    fun update() {
        if (!hasMedia) {
            session.isActive = false
            notifications.cancel(NOTIFICATION_ID)
            return
        }
        session.setPlaybackState(playbackState())
        updateMetadata()
        session.isActive = true
        notifications.notify(NOTIFICATION_ID, notification())
    }

    fun notification(): Notification {
        val metadata = player.mediaMetadata
        return Notification.Builder(service, CHANNEL)
            .setSmallIcon(R.drawable.ic_music_note)
            .setContentTitle(metadata.title)
            .setContentText(metadata.artist)
            .setLargeIcon(artwork)
            .setContentIntent(openApp)
            .setDeleteIntent(stop) // Swiping the paused notification away stops the player.
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken))
            .build()
    }

    fun hide() {
        session.isActive = false
        notifications.cancel(NOTIFICATION_ID)
    }

    fun release() {
        hide()
        session.release()
        artExecutor.shutdownNow()
    }

    private fun playbackState(): PlaybackState {
        val state = when {
            player.playerError != null -> PlaybackState.STATE_ERROR
            player.isPlaying -> PlaybackState.STATE_PLAYING
            player.playWhenReady && player.playbackState == Player.STATE_BUFFERING -> PlaybackState.STATE_BUFFERING
            player.playbackState == Player.STATE_ENDED -> PlaybackState.STATE_STOPPED
            else -> PlaybackState.STATE_PAUSED
        }
        val builder = PlaybackState.Builder()
        for (button in buttons) {
            builder.addCustomAction(PlaybackState.CustomAction.Builder(button.action, button.label(), button.icon()).build())
        }
        return builder
            .setActions(ACTIONS)
            .setState(state, player.currentPosition, if (player.isPlaying) 1f else 0f, SystemClock.elapsedRealtime())
            .setErrorMessage(player.playerError?.localizedMessage)
            .build()
    }

    private fun updateMetadata() {
        val metadata = player.mediaMetadata
        val bytes = metadata.artworkData
        // The player hands out a fresh copy of the bytes whenever its metadata changes.
        if (!(bytes contentEquals artBytes)) {
            artBytes = bytes
            artwork = null
            if (bytes != null) {
                artExecutor.execute {
                    val bitmap = Artwork.decode(bytes, ART_PX)
                    main.post {
                        if (artBytes === bytes && bitmap != null) {
                            artwork = bitmap
                            metadataKey = null
                            update()
                        }
                    }
                }
            }
        }
        val duration = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
        val key = listOf(metadata.title, metadata.artist, duration, artwork)
        if (key == metadataKey) return
        metadataKey = key
        session.setMetadata(
            MediaMetadata.Builder()
                .putText(MediaMetadata.METADATA_KEY_TITLE, metadata.title)
                .putText(MediaMetadata.METADATA_KEY_ARTIST, metadata.artist)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, duration)
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, artwork)
                .build(),
        )
    }

    companion object {
        const val NOTIFICATION_ID = 1
        private const val CHANNEL = "playback"
        private const val ART_PX = 320

        private const val ACTIONS = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or
            PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP
    }
}
