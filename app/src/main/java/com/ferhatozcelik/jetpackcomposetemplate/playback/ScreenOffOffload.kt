package com.ferhatozcelik.jetpackcomposetemplate.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences
import androidx.media3.common.util.UnstableApi

/**
 * Hands decoding to the phone's audio chip ("offload") only while the screen is off.
 *
 * With offload, the chip decodes MP3 and AAC (and whatever else this phone's chip supports;
 * Android tells ExoPlayer) from a large buffer while the main processor sleeps, which saves
 * battery on long listening. Its weak spot is seeking: after quick repeated seeks the chip
 * can stop asking for data, leaving playback silent. Seeks happen with the screen on, so it is
 * turned off then, and also right before any seek that arrives with the screen off (from the
 * lock screen or a Bluetooth device).
 *
 * Gapless playback is required, so offload is only used if the chip can do it without gaps.
 */
@OptIn(UnstableApi::class)
class ScreenOffOffload(private val context: Context, private val player: Player) {

    private var enabled = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> setEnabled(true)
                Intent.ACTION_SCREEN_ON -> setEnabled(false)
            }
        }
    }

    fun register() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
    }

    fun unregister() {
        context.unregisterReceiver(receiver)
    }

    /** Call before seeking. */
    fun disableForSeek() = setEnabled(false)

    private fun setEnabled(enable: Boolean) {
        if (enable == enabled) return
        enabled = enable
        val preferences = AudioOffloadPreferences.Builder()
            .setAudioOffloadMode(
                if (enable) AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
                else AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED,
            )
            .setIsGaplessSupportRequired(true)
            .build()
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setAudioOffloadPreferences(preferences)
            .build()
    }
}
