package com.ferhatozcelik.jetpackcomposetemplate.repeat

import androidx.media3.common.MediaItem
import androidx.media3.common.Player

/**
 * The A–B loop: press once to mark A at the playing position, again to mark B and loop
 * that stretch, and once more to go back to the whole song (from where it is).
 *
 * The playing queue item is swapped for a clipped copy held on repeat-one, and swapped back
 * afterwards; the queue is otherwise untouched. Moving to another song ends the loop.
 * Main thread only.
 */
class AbLoop(private val player: Player, private val repeat: RepeatController) : Player.Listener {

    sealed interface State {
        data object Off : State

        /** A is marked; [startMs] is from the start of the file. */
        data class Marked(val index: Int, val startMs: Long) : State

        /** Looping [part] of the item at [index]; [original] is the item it replaced. */
        data class Looping(val index: Int, val part: Part, val original: MediaItem, val loop: MediaItem) : State
    }

    var state: State = State.Off
        private set

    private val listeners = mutableListOf<() -> Unit>()

    init {
        player.addListener(this)
    }

    fun addListener(listener: () -> Unit) {
        listeners += listener
    }

    fun removeListener(listener: () -> Unit) {
        listeners -= listener
    }

    /** The A–B button. */
    fun press() {
        val item = player.currentMediaItem ?: return
        val index = player.currentMediaItemIndex
        val position = QueueItems.clipStartMs(item) + player.currentPosition
        when (val s = state) {
            State.Off -> setState(State.Marked(index, position))
            is State.Marked -> {
                val start = minOf(s.startMs, position)
                val end = maxOf(s.startMs, position)
                if (index != s.index || end - start < MIN_LENGTH_MS) {
                    setState(State.Marked(index, position)) // Too short, or another song: mark A again.
                } else {
                    startLoop(index, item, Part(start, end))
                }
            }
            is State.Looping -> stop(continueAtMs = position)
        }
    }

    /** Ends the loop (or forgets a marked A) without moving playback. */
    fun cancel() {
        when (val s = state) {
            State.Off -> Unit
            is State.Marked -> setState(State.Off)
            is State.Looping -> stop(continueAtMs = QueueItems.clipStartMs(s.loop) + player.currentPosition)
        }
    }

    /** Forgets the loop without touching the queue, which is about to be replaced. */
    fun forget() {
        val wasLooping = state is State.Looping
        if (state != State.Off) setState(State.Off)
        if (wasLooping) repeat.setOverride(null)
    }

    private fun startLoop(index: Int, original: MediaItem, part: Part) {
        val loop = original.buildUpon().setClippingConfiguration(QueueItems.clipping(part)).build()
        setState(State.Looping(index, part, original, loop))
        repeat.setOverride(Player.REPEAT_MODE_ONE)
        player.replaceMediaItem(index, loop)
        player.seekTo(index, 0L)
    }

    private fun stop(continueAtMs: Long) {
        val s = state as? State.Looping ?: return
        setState(State.Off)
        restore(s, continueAtMs)
        repeat.setOverride(null)
    }

    /** Puts the original item back, keeping the tags read while looping. */
    private fun restore(s: State.Looping, continueAtMs: Long?) {
        if (s.index >= player.mediaItemCount) return
        val current = player.getMediaItemAt(s.index)
        if (current.localConfiguration?.uri != s.original.localConfiguration?.uri) return
        player.replaceMediaItem(s.index, s.original.buildUpon().setMediaMetadata(current.mediaMetadata).build())
        if (continueAtMs != null) {
            val within = continueAtMs - QueueItems.clipStartMs(s.original)
            player.seekTo(s.index, within.coerceAtLeast(0L))
        }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        when (val s = state) {
            State.Off -> Unit
            is State.Marked -> if (player.currentMediaItemIndex != s.index) setState(State.Off)
            is State.Looping -> {
                // Our own swap and the loop repeating keep us on the same item.
                val stillLooping = player.currentMediaItemIndex == s.index &&
                    player.currentMediaItem?.clippingConfiguration == s.loop.clippingConfiguration
                if (!stillLooping) {
                    setState(State.Off)
                    restore(s, continueAtMs = null)
                    repeat.setOverride(null)
                }
            }
        }
    }

    private fun setState(newState: State) {
        state = newState
        listeners.toList().forEach { it() }
    }

    private companion object {
        const val MIN_LENGTH_MS = 100L
    }
}
