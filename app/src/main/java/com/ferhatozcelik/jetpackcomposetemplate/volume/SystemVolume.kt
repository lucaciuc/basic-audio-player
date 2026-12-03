package com.ferhatozcelik.jetpackcomposetemplate.volume

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager

/**
 * Android's media volume on the device music plays on. With Bluetooth absolute volume (on by
 * default) this is also the headphones' own volume. [onChanged] runs when it changes in any
 * way: volume keys, the headphones' buttons, another app, a new device. Changes are watched
 * only between [start] and [stop]. Main thread only.
 */
class SystemVolume(private val context: Context, private val onChanged: () -> Unit) {

    private val audio = context.getSystemService(AudioManager::class.java)
    private var started = false

    val min: Int get() = audio.getStreamMinVolume(STREAM)
    val max: Int get() = audio.getStreamMaxVolume(STREAM)
    val index: Int get() = audio.getStreamVolume(STREAM)

    /** True on devices where Android's volume does nothing. */
    val isFixed: Boolean get() = audio.isVolumeFixed

    /** Android shows its hearing-safety warning by itself when a step needs it. */
    fun set(index: Int) = audio.setStreamVolume(STREAM, index.coerceIn(min, max), 0)

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = onChanged()
    }

    fun start() {
        if (started) return
        val filter = IntentFilter().apply {
            addAction(VOLUME_CHANGED)
            addAction(MUTE_CHANGED)
            addAction(DEVICES_CHANGED)
        }
        // Android's own broadcasts: protected, so no other app can send them.
        context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        started = true
    }

    fun stop() {
        if (!started) return
        context.unregisterReceiver(receiver)
        started = false
    }

    private companion object {
        const val STREAM = AudioManager.STREAM_MUSIC

        // Not named in the SDK, but sent by Android for every volume change since its first
        // versions; the system volume panel and many apps rely on them.
        const val VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"
        const val MUTE_CHANGED = "android.media.STREAM_MUTE_CHANGED_ACTION"
        const val DEVICES_CHANGED = "android.media.STREAM_DEVICES_CHANGED_ACTION"
    }
}
