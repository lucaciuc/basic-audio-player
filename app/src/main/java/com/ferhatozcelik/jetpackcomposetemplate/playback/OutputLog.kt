package com.ferhatozcelik.jetpackcomposetemplate.playback

import android.content.Context
import android.os.PowerManager
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime
import androidx.media3.exoplayer.audio.AudioSink

/**
 * The last few audio outputs the player opened, for the info screen: what came in, which
 * decoder handled it (or whether the audio chip did) and what went to the speaker. Lives
 * only as long as the app's process; nothing is written to storage.
 */
object OutputLog {

    class Entry(
        val timeMs: Long,
        val title: String?,
        val input: String,
        /** The decoder, or null when the audio chip decoded (offload) or none was needed (PCM). */
        val decoder: String?,
        val output: String,
        val offload: Boolean,
        val screenOff: Boolean,
    )

    private const val MAX = 20
    private val entries = ArrayDeque<Entry>()

    @Synchronized
    fun add(entry: Entry) {
        if (entries.size == MAX) entries.removeFirst()
        entries.addLast(entry)
    }

    /** Newest first. */
    @Synchronized
    fun snapshot(): List<Entry> = entries.reversed()
}

/** Fills [OutputLog] from the player's events. Called on the main thread. */
@OptIn(UnstableApi::class)
class OutputMonitor(context: Context, private val player: Player) : AnalyticsListener {

    private val power = context.getSystemService(PowerManager::class.java)
    private var input: Format? = null
    private var decoder: String? = null

    override fun onAudioInputFormatChanged(eventTime: EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
        input = format
    }

    override fun onAudioDecoderInitialized(
        eventTime: EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long,
    ) {
        decoder = decoderName
    }

    override fun onAudioDecoderReleased(eventTime: EventTime, decoderName: String) {
        if (decoder == decoderName) decoder = null
    }

    override fun onAudioTrackInitialized(eventTime: EventTime, audioTrackConfig: AudioSink.AudioTrackConfig) {
        // Files decoded in the app reach ExoPlayer as PCM; name the library that decoded them.
        val native = player.currentMediaItem?.localConfiguration?.uri?.let(NativeRoutes::kindOf)
        OutputLog.add(
            OutputLog.Entry(
                timeMs = System.currentTimeMillis(),
                title = player.mediaMetadata.title?.toString(),
                input = input?.let(AudioText::input) ?: "?",
                decoder = when {
                    audioTrackConfig.offload -> null
                    native != null -> "${native.library}, built into the app"
                    else -> decoder
                },
                output = AudioText.output(audioTrackConfig.encoding, audioTrackConfig.sampleRate, audioTrackConfig.channelConfig),
                offload = audioTrackConfig.offload,
                screenOff = !power.isInteractive,
            ),
        )
    }
}
