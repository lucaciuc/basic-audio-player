package com.ferhatozcelik.jetpackcomposetemplate.repeat

import androidx.media3.common.Player

/**
 * The repeat setting and the counting that turns it into ExoPlayer's three repeat modes.
 * No Android code, so it is unit-tested directly; [RepeatController] feeds it the player's
 * events.
 *
 * - [Mode.ALL] with a count plays the whole queue that many times, then stops.
 * - [Mode.ONE] with a count plays each song that many times, then moves on.
 * - A count of 0 means forever.
 */
class RepeatPolicy {

    enum class Mode { OFF, ALL, ONE }

    /** How the player moved to the item now playing. */
    enum class Move {
        /** The same item again, by repeat (or the only item of the queue, wrapping). */
        SAME_AGAIN,

        /** From the last item of the queue back to the first, by repeat-all. */
        WRAP,

        /** On to the next item by itself. */
        NEXT,

        /** The listener chose another item: skip, seek, tap. */
        JUMP,
    }

    var mode = Mode.OFF
        private set

    /** Total plays, of the queue ([Mode.ALL]) or of each song ([Mode.ONE]); 0 = forever. */
    var count = 0
        private set

    /** Which play this is, from 1: the pass through the queue, or the play of this song. */
    var progress = 1
        private set

    /** While set (by the A–B loop), the player uses this mode and nothing is counted. */
    var override: Int? = null

    fun set(mode: Mode, count: Int) {
        this.mode = mode
        this.count = if (mode == Mode.OFF || count < 2) 0 else count.coerceAtMost(MAX_COUNT)
        progress = 1
    }

    /** A new queue, or playing again after the end: counting starts over. */
    fun restart() {
        progress = 1
    }

    fun onMove(move: Move) {
        if (override != null) return
        when (mode) {
            Mode.OFF -> Unit
            Mode.ALL -> if (move == Move.WRAP || move == Move.SAME_AGAIN) progress++
            Mode.ONE -> progress = if (move == Move.SAME_AGAIN) progress + 1 else 1
        }
    }

    /** The ExoPlayer repeat mode for now: on the last counted play, repeating stops. */
    fun playerMode(): Int {
        override?.let { return it }
        val last = count != 0 && progress >= count
        return when (mode) {
            Mode.OFF -> Player.REPEAT_MODE_OFF
            Mode.ALL -> if (last) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ALL
            Mode.ONE -> if (last) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ONE
        }
    }

    companion object {
        const val MAX_COUNT = 99
    }
}
