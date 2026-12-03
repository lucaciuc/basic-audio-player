package com.ferhatozcelik.jetpackcomposetemplate.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink

/**
 * With a USB DAC connected, asks Android to run its mixer at each track's own sample rate
 * (up to what the DAC supports), so a 96, 192 or 768 kHz file reaches the DAC without being
 * resampled to 48 kHz. Bluetooth and the speakers are unaffected.
 *
 * The request is made right before ExoPlayer opens its audio output for a new format, which
 * is the only moment Android applies it. If the DAC doesn't offer the rate, Android mixes as
 * usual.
 */
@OptIn(UnstableApi::class)
class UsbRateMatchingAudioSink(context: Context, sink: AudioSink) : ForwardingAudioSink(sink) {

    private val audioManager = context.getSystemService(AudioManager::class.java)
    private var applied: Pair<Int, AudioMixerAttributes>? = null // Device id and attributes

    override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) {
        try {
            matchUsbRate(audioSinkConfig.format)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Couldn't set the USB output rate", e)
        }
        super.configure(audioSinkConfig)
    }

    private fun matchUsbRate(format: Format) {
        if (format.sampleMimeType != MimeTypes.AUDIO_RAW) return // Offloaded MP3/AAC never goes to USB.
        val device = audioManager.getAudioDevicesForAttributes(ATTRIBUTES).firstOrNull { it.type in USB_TYPES }
        if (device == null) {
            applied = null
            return
        }
        val best = audioManager.getSupportedMixerAttributes(device)
            .filter {
                it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_DEFAULT &&
                    it.format.sampleRate == format.sampleRate &&
                    it.format.channelCount == format.channelCount
            }
            .maxByOrNull { ENCODING_PREFERENCE.indexOf(it.format.encoding) }
        if (best == null) {
            if (applied?.first == device.id) audioManager.clearPreferredMixerAttributes(ATTRIBUTES, device)
            applied = null
            return
        }
        if (applied?.first == device.id && applied?.second == best) return
        if (audioManager.setPreferredMixerAttributes(ATTRIBUTES, device, best)) {
            applied = device.id to best
        }
    }

    companion object {
        private const val TAG = "UsbRateMatching"

        /** The attributes the player uses (media, music). Also read by the info screen. */
        val ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

        val USB_TYPES = setOf(AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY)

        // Least to most preferred. High-resolution files arrive as float, so a float mixer
        // passes them on unchanged; 32-bit and 24-bit integer still carry 24-bit audio exactly.
        private val ENCODING_PREFERENCE = listOf(
            AudioFormat.ENCODING_PCM_16BIT,
            AudioFormat.ENCODING_PCM_24BIT_PACKED,
            AudioFormat.ENCODING_PCM_32BIT,
            AudioFormat.ENCODING_PCM_FLOAT,
        )
    }
}
