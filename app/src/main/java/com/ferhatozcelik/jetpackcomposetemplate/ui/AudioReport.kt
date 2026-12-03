package com.ferhatozcelik.jetpackcomposetemplate.ui

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.text.format.DateFormat
import com.ferhatozcelik.jetpackcomposetemplate.Features
import com.ferhatozcelik.jetpackcomposetemplate.R
import com.ferhatozcelik.jetpackcomposetemplate.playback.AudioText
import com.ferhatozcelik.jetpackcomposetemplate.playback.OutputLog
import com.ferhatozcelik.jetpackcomposetemplate.playback.UsbRateMatchingAudioSink
import com.ferhatozcelik.jetpackcomposetemplate.playback.orderDecoders
import com.ferhatozcelik.jetpackcomposetemplate.volume.AbsoluteVolume
import com.ferhatozcelik.jetpackcomposetemplate.volume.AppVolume
import com.ferhatozcelik.jetpackcomposetemplate.volume.VolumeMath
import java.util.Date
import java.util.Locale

/**
 * What this phone's audio hardware can do, asked straight from Android: the same questions
 * ExoPlayer asks before it decides how to play a file. Blocking: run off the main thread.
 */
class AudioReport(private val context: Context) {

    class Section(val title: String, val body: String)

    private val audio = context.getSystemService(AudioManager::class.java)
    private val attributes = UsbRateMatchingAudioSink.ATTRIBUTES

    fun build(): List<Section> = listOf(
        Section(context.getString(R.string.info_output), output()),
        Section(context.getString(R.string.info_volume), volume()),
        Section(context.getString(R.string.info_offload), offload()),
        Section(context.getString(R.string.info_usb), usb()),
        Section(context.getString(R.string.info_decoders), decoders()),
        Section(context.getString(R.string.info_history), history()),
    )

    /** Where music goes right now, and what each device accepts. */
    private fun output() = buildString {
        val devices = audio.getAudioDevicesForAttributes(attributes)
        for (device in devices) {
            appendLine(AudioText.device(device))
            appendLine("  Rates: " + device.sampleRates.list { AudioText.hz(it) })
            appendLine("  Formats: " + device.encodings.list { AudioText.encoding(it) })
            appendLine("  Channels: " + device.channelCounts.list { it.toString() })
        }
        val rate = audio.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)
        val frames = audio.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)
        if (rate != null) append("Android's mixer runs at ${AudioText.hz(rate.toInt())}, $frames frames per buffer.")
    }.trimEnd()

    /**
     * Android's media volume, the app's own, and whether Bluetooth headphones keep a volume
     * of their own ("Disable absolute volume"), as far as an app can tell.
     */
    private fun volume() = buildString {
        val device = audio.getAudioDevicesForAttributes(attributes).firstOrNull()
        val stream = AudioManager.STREAM_MUSIC
        val index = audio.getStreamVolume(stream)
        val lowest = maxOf(audio.getStreamMinVolume(stream), 1)
        append("Android media volume: step $index of ${audio.getStreamMaxVolume(stream)}")
        appendLine(device?.let { " on ${AudioText.device(it)}" }.orEmpty())
        if (device != null) {
            val now = runCatching { audio.getStreamVolumeDb(stream, index, device.type) }.getOrNull()
            val low = runCatching { audio.getStreamVolumeDb(stream, lowest, device.type) }.getOrNull()
            if (now != null && low != null) {
                appendLine("  Android's curve for this device: step $index = ${decibels(now)}, step $lowest = ${decibels(low)}")
                appendLine("  (where Android turns the sound down itself; with absolute volume the headphones do it)")
            }
        }
        if (audio.isVolumeFixed) appendLine("  Fixed volume: Android's slider does nothing on this phone.")
        if (Features.VOLUME) appendLine("App volume on this device: ${VolumeMath.label(AppVolume.savedDb(context, device))}")
        appendLine()

        val report = AbsoluteVolume.read()
        append("\"Disable absolute volume\" (Developer options): ")
        appendLine(
            when (report.state) {
                AbsoluteVolume.State.DISABLED -> "on. Bluetooth headphones keep their own volume besides Android's."
                AbsoluteVolume.State.NOT_DISABLED -> "off. Headphones that support it share Android's volume."
                AbsoluteVolume.State.NOT_VISIBLE ->
                    "can't tell. Android hides it from apps, or it was never switched (then it's off)."
            },
        )
        if (report.related.isNotEmpty()) {
            appendLine("Volume-related Bluetooth properties apps can see:")
            for ((key, value) in report.related) appendLine("  $key = $value")
        }
        append("Samsung's \"Media volume sync\" switch in the Bluetooth settings does the same per device; apps can't read it.")
    }.trimEnd()

    private fun decibels(db: Float): String =
        if (db.isInfinite()) "muted" else String.format(Locale.getDefault(), "%.1f dB", db)

    /** Which formats the audio chip can decode by itself on the current output. */
    private fun offload() = buildString {
        val device = audio.getAudioDevicesForAttributes(attributes).firstOrNull()
        if (device != null) appendLine("For: ${AudioText.device(device)}\n")
        for ((name, encoding, rate) in OFFLOAD_FORMATS) {
            val format = AudioFormat.Builder()
                .setEncoding(encoding)
                .setSampleRate(rate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .build()
            val support = runCatching { AudioManager.getDirectPlaybackSupport(format, attributes) }.getOrDefault(0)
            val answer = when {
                support and GAPLESS == GAPLESS -> R.string.offload_gapless
                support and AudioManager.DIRECT_PLAYBACK_OFFLOAD_SUPPORTED != 0 -> R.string.offload_no_gapless
                else -> R.string.offload_no
            }
            appendLine("$name: ${context.getString(answer)}")
        }
        appendLine()
        append(context.getString(R.string.info_offload_note))
    }

    /** A USB DAC's formats, and the one the app picked for the current track. */
    private fun usb(): String {
        val devices = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .filter { it.type in UsbRateMatchingAudioSink.USB_TYPES }
        if (devices.isEmpty()) return context.getString(R.string.info_usb_none)
        return buildString {
            for (device in devices) {
                appendLine(AudioText.device(device))
                val mixer = audio.getSupportedMixerAttributes(device)
                if (mixer.isEmpty()) {
                    appendLine("  Android reports no selectable mixer formats for it.")
                } else {
                    appendLine("  Mixer formats it offers:")
                    for (m in mixer) appendLine("  • ${mixerText(m)}")
                }
                val preferred = audio.getPreferredMixerAttributes(attributes, device)
                appendLine(
                    if (preferred != null) "  In use now (set by this app): ${mixerText(preferred)}"
                    else "  In use now: Android's default",
                )
            }
        }.trimEnd()
    }

    private fun mixerText(m: AudioMixerAttributes): String {
        val f = m.format
        val behavior = if (m.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT) " (bit-perfect)" else ""
        return AudioText.output(f.encoding, f.sampleRate, f.channelMask) + behavior
    }

    /** Android's decoders per format, in the order ExoPlayer tries them. */
    private fun decoders() = buildString {
        val codecs = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { !it.isEncoder && !it.isAlias }
        for (mime in DECODER_MIMES) {
            val matching = orderDecoders(mime, codecs.filter { info -> info.supportedTypes.any { it.equals(mime, ignoreCase = true) } }) { it.name }
            appendLine(AudioText.mime(mime) + ":")
            if (matching.isEmpty()) appendLine("  none")
            matching.forEachIndexed { i, info ->
                appendLine("  ${info.name}${if (i == 0) " (preferred)" else ""}")
                appendLine("    ${kind(info)}, ${limits(info, mime)}")
            }
        }
        append(context.getString(R.string.info_decoders_note))
    }

    private fun kind(info: MediaCodecInfo) = when {
        info.isHardwareAccelerated -> "hardware"
        info.isVendor -> "Samsung software"
        else -> "Android software"
    }

    private fun limits(info: MediaCodecInfo, mime: String): String {
        val caps = runCatching { info.getCapabilitiesForType(mime).audioCapabilities }.getOrNull() ?: return "?"
        val rates = caps.supportedSampleRates?.takeIf { it.isNotEmpty() }?.let { r -> "${AudioText.hz(r.min())} to ${AudioText.hz(r.max())}" }
            ?: caps.supportedSampleRateRanges.let { r ->
                if (r.isEmpty()) "?" else "${AudioText.hz(r.minOf { it.lower })} to ${AudioText.hz(r.maxOf { it.upper })}"
            }
        return "$rates, up to ${caps.maxInputChannelCount} channels"
    }

    /** What the player actually did, newest first. */
    private fun history(): String {
        val entries = OutputLog.snapshot()
        if (entries.isEmpty()) return context.getString(R.string.info_history_empty)
        val time = DateFormat.getTimeFormat(context)
        return entries.joinToString("\n\n") { e ->
            buildString {
                append(time.format(Date(e.timeMs)))
                append(if (e.screenOff) ", screen off" else ", screen on")
                e.title?.let { append(" · ").append(it) }
                append("\n  In: ").append(e.input)
                append("\n  Decoded by: ").append(
                    when {
                        e.offload -> "the audio chip (offload)"
                        e.decoder != null -> e.decoder
                        else -> "nothing needed (PCM)"
                    },
                )
                append("\n  Out: ").append(e.output)
            }
        }
    }

    private fun IntArray.list(name: (Int) -> String) =
        if (isEmpty()) "any" else distinct().sorted().joinToString(", ", transform = name)

    private companion object {
        const val GAPLESS = AudioManager.DIRECT_PLAYBACK_OFFLOAD_GAPLESS_SUPPORTED

        /** The formats ExoPlayer can hand to the chip. FLAC, Vorbis and PCM never go there. */
        val OFFLOAD_FORMATS = listOf(
            Triple("MP3", AudioFormat.ENCODING_MP3, 44_100),
            Triple("AAC-LC", AudioFormat.ENCODING_AAC_LC, 44_100),
            Triple("HE-AAC", AudioFormat.ENCODING_AAC_HE_V1, 44_100),
            Triple("HE-AAC v2", AudioFormat.ENCODING_AAC_HE_V2, 44_100),
            Triple("xHE-AAC", AudioFormat.ENCODING_AAC_XHE, 48_000),
            Triple("Opus", AudioFormat.ENCODING_OPUS, 48_000),
        )

        val DECODER_MIMES = listOf(
            "audio/mpeg", "audio/mp4a-latm", "audio/opus", "audio/vorbis", "audio/flac", "audio/alac", "audio/raw",
        )
    }
}
