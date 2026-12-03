package com.ferhatozcelik.jetpackcomposetemplate.volume

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.media3.common.Player
import com.ferhatozcelik.jetpackcomposetemplate.playback.UsbRateMatchingAudioSink

/**
 * The app's own volume, on top of Android's. It is kept per output device, as Android keeps
 * its media volume per device, and applied as ExoPlayer's volume (a gain in Android's mixer,
 * so it works with offload too). At 0 dB the samples are left as they are. Main thread only.
 */
class AppVolume(context: Context, private val player: Player) {

    private val audio = context.getSystemService(AudioManager::class.java)
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableListOf<() -> Unit>()
    private var key: String? = null

    /** Where music plays now, or null if Android didn't say. */
    var output: AudioDeviceInfo? = null
        private set

    /** The app volume on [output], from [VolumeMath.MIN_DB] to 0 dB. */
    var db = 0f
        private set

    private val refreshLater = Runnable { refresh() }
    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = refreshSoon()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = refreshSoon()
    }

    init {
        audio.registerAudioDeviceCallback(devices, main)
        refresh()
    }

    fun addListener(listener: () -> Unit) {
        listeners += listener
    }

    fun removeListener(listener: () -> Unit) {
        listeners -= listener
    }

    /** Checks which device plays, and switches to that device's app volume. */
    fun refresh() {
        val device = audio.getAudioDevicesForAttributes(UsbRateMatchingAudioSink.ATTRIBUTES).firstOrNull()
        val newKey = keyOf(device)
        val changed = newKey != key || device?.id != output?.id
        output = device
        if (newKey != key) {
            key = newKey
            db = prefs.getFloat(newKey, 0f).coerceIn(VolumeMath.MIN_DB, 0f)
            player.volume = VolumeMath.gain(db)
        }
        if (changed) notifyListeners()
    }

    /** Sets the app volume on the current output; [save] it once the finger lifts. */
    fun set(db: Float, save: Boolean) {
        this.db = db.coerceIn(VolumeMath.MIN_DB, 0f)
        player.volume = VolumeMath.gain(this.db)
        if (save) key?.let { prefs.edit().putFloat(it, this.db).apply() }
        notifyListeners()
    }

    fun release() {
        audio.unregisterAudioDeviceCallback(devices)
        main.removeCallbacks(refreshLater)
    }

    /** Android moves the music to a new device a moment after it appears: check now and shortly after. */
    private fun refreshSoon() {
        refresh()
        main.removeCallbacks(refreshLater)
        main.postDelayed(refreshLater, 700)
    }

    private fun notifyListeners() = listeners.toList().forEach { it() }

    companion object {
        private const val PREFS = "app_volume"

        /** The phone's speaker is one device; anything else is told apart by type and name. */
        fun keyOf(device: AudioDeviceInfo?): String = when (device?.type) {
            null, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE -> "speaker"
            else -> "${device.type}:${device.productName}"
        }

        /** The app volume saved for [device], for the info screen. */
        fun savedDb(context: Context, device: AudioDeviceInfo?): Float =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getFloat(keyOf(device), 0f)
    }
}
