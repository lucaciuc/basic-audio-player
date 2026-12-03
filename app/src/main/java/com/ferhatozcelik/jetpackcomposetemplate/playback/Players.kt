package com.ferhatozcelik.jetpackcomposetemplate.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory

/**
 * The player, set up for local music files:
 *
 * - Only an audio renderer. ExoPlayer's default factory also creates video, text and
 *   metadata renderers, which an audio player never uses.
 * - Float output, so 24-bit and 32-bit audio keeps its resolution instead of being cut to
 *   16-bit (16-bit files still play as 16-bit).
 * - Files that need a native decoder are routed through one (see [RoutingDataSourceFactory]).
 * - The few FLAC files that still reach Android's decoders (FLAC inside Ogg, or without a
 *   stated length) get the stock Android decoder instead of Samsung's, which garbles 24-bit
 *   audio when asked for float output.
 * - Playback starts once a quarter second is buffered instead of a full second: files on the
 *   phone load far faster than they play.
 */
@OptIn(UnstableApi::class)
fun buildPlayer(context: Context): ExoPlayer {
    val decoders = MediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
        orderDecoders(mimeType, MediaCodecUtil.getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)) { it.name }
    }
    val renderers = RenderersFactory { handler, _, audioListener, _, _ ->
        val sink = DefaultAudioSink.Builder(context).setEnableFloatOutput(true).build()
        arrayOf(
            MediaCodecAudioRenderer(
                context, decoders, handler, audioListener, UsbRateMatchingAudioSink(context, sink),
            ),
        )
    }
    return ExoPlayer.Builder(context, renderers)
        .setMediaSourceFactory(DefaultMediaSourceFactory(RoutingDataSourceFactory(context)))
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            /* handleAudioFocus = */ true,
        )
        .setHandleAudioBecomingNoisy(true) // Pause when headphones are unplugged
        .setWakeMode(C.WAKE_MODE_LOCAL) // Keep decoding with the screen off
        .setLoadControl(
            DefaultLoadControl.Builder()
                .setBufferDurationsMsForLocalPlayback(
                    DefaultLoadControl.DEFAULT_MIN_BUFFER_FOR_LOCAL_PLAYBACK_MS,
                    DefaultLoadControl.DEFAULT_MAX_BUFFER_FOR_LOCAL_PLAYBACK_MS,
                    /* bufferForPlaybackMs = */ 250,
                    DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_FOR_LOCAL_PLAYBACK_MS,
                )
                .build(),
        )
        .build()
}

/** Formats for which Android's own (AOSP, "c2.android.") decoder is put ahead of the vendor's. */
private val PREFER_STOCK_DECODER = setOf(MimeTypes.AUDIO_FLAC)

/** Orders decoder names the way the player tries them. Also used by the info screen. */
fun <T> orderDecoders(mimeType: String, decoders: List<T>, name: (T) -> String): List<T> =
    if (mimeType in PREFER_STOCK_DECODER) decoders.sortedBy { !name(it).startsWith("c2.android.") } else decoders


/**
 * ExoPlayer reads the phone's decoder list once per process, right before the first song.
 * Reading it ahead, off the main thread, takes that wait out of the first tap.
 */
@OptIn(UnstableApi::class)
fun warmDecoderCache() {
    Thread {
        for (mimeType in arrayOf(MimeTypes.AUDIO_MPEG, MimeTypes.AUDIO_AAC, MimeTypes.AUDIO_FLAC, MimeTypes.AUDIO_OPUS, MimeTypes.AUDIO_VORBIS)) {
            MediaCodecUtil.warmDecoderInfoCache(mimeType, /* secure = */ false, /* tunneling = */ false)
        }
    }.start()
}
