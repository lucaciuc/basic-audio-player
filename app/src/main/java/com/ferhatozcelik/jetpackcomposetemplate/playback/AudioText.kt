package com.ferhatozcelik.jetpackcomposetemplate.playback

import android.media.AudioDeviceInfo
import android.media.AudioFormat
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import java.util.Locale

/** Short, readable names for audio formats and devices, for the info screen. */
@OptIn(UnstableApi::class)
object AudioText {

    fun hz(rate: Int): String = String.format(Locale.getDefault(), "%,d Hz", rate)

    fun input(format: Format): String {
        val parts = mutableListOf<String>()
        if (format.sampleMimeType == MimeTypes.AUDIO_RAW) {
            parts += encoding(format.pcmEncoding)
        } else {
            parts += mime(format.sampleMimeType)
            // Lossless formats state their bit depth; lossy ones have none.
            if (format.pcmEncoding != Format.NO_VALUE) parts += bits(format.pcmEncoding)
        }
        if (format.sampleRate != Format.NO_VALUE) parts += hz(format.sampleRate)
        if (format.channelCount != Format.NO_VALUE) parts += channels(format.channelCount)
        return parts.joinToString(", ")
    }

    fun output(encoding: Int, sampleRate: Int, channelMask: Int): String =
        "${encoding(encoding)}, ${hz(sampleRate)}, ${channelMask(channelMask)}"

    fun mime(mime: String?): String = when (mime) {
        MimeTypes.AUDIO_MPEG -> "MP3"
        MimeTypes.AUDIO_AAC -> "AAC"
        MimeTypes.AUDIO_OPUS -> "Opus"
        MimeTypes.AUDIO_VORBIS -> "Vorbis"
        MimeTypes.AUDIO_FLAC -> "FLAC"
        MimeTypes.AUDIO_ALAC -> "ALAC"
        MimeTypes.AUDIO_RAW -> "PCM"
        null -> "?"
        else -> mime
    }

    fun encoding(encoding: Int): String = when (encoding) {
        C.ENCODING_PCM_8BIT -> "8-bit PCM"
        C.ENCODING_PCM_16BIT, C.ENCODING_PCM_16BIT_BIG_ENDIAN -> "16-bit PCM"
        C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> "24-bit PCM"
        C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN -> "32-bit PCM"
        C.ENCODING_PCM_FLOAT -> "32-bit float"
        C.ENCODING_PCM_DOUBLE -> "64-bit float"
        AudioFormat.ENCODING_MP3 -> "MP3"
        AudioFormat.ENCODING_AAC_LC -> "AAC-LC"
        AudioFormat.ENCODING_AAC_HE_V1 -> "HE-AAC"
        AudioFormat.ENCODING_AAC_HE_V2 -> "HE-AAC v2"
        AudioFormat.ENCODING_AAC_XHE -> "xHE-AAC"
        AudioFormat.ENCODING_OPUS -> "Opus"
        else -> "encoding $encoding"
    }

    private fun bits(pcm: Int): String = when (pcm) {
        C.ENCODING_PCM_8BIT -> "8-bit"
        C.ENCODING_PCM_16BIT, C.ENCODING_PCM_16BIT_BIG_ENDIAN -> "16-bit"
        C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> "24-bit"
        C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN, C.ENCODING_PCM_FLOAT -> "32-bit"
        else -> encoding(pcm)
    }

    fun channels(count: Int): String = when (count) {
        1 -> "mono"
        2 -> "stereo"
        else -> "$count channels"
    }

    fun channelMask(mask: Int): String = channels(Integer.bitCount(mask))

    fun device(device: AudioDeviceInfo): String {
        val type = when (device.type) {
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE -> "Phone speaker"
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "Earpiece"
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired headphones"
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth"
            AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_BLE_BROADCAST -> "Bluetooth LE Audio"
            AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB"
            AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_HDMI_ARC, AudioDeviceInfo.TYPE_HDMI_EARC -> "HDMI"
            else -> "Device type ${device.type}"
        }
        val name = device.productName?.toString()?.trim()
        return if (name.isNullOrEmpty() || device.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) type else "$type: $name"
    }
}
