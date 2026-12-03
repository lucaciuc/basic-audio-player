package com.ferhatozcelik.jetpackcomposetemplate.repeat

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player

/**
 * Applies [RepeatPolicy] to the player: tells it each move the player makes, and sets the
 * player's repeat mode from it. Also keeps the repeat and shuffle settings across restarts.
 * Main thread only.
 */
class RepeatController(context: Context, private val player: Player) : Player.Listener {

    val policy = RepeatPolicy()

    private val prefs = context.getSharedPreferences("repeat", Context.MODE_PRIVATE)
    private val listeners = mutableListOf<() -> Unit>()
    private var lastIndex = player.currentMediaItemIndex
    private var lastState = player.playbackState

    init {
        val mode = RepeatPolicy.Mode.entries.getOrElse(prefs.getInt(KEY_MODE, 0)) { RepeatPolicy.Mode.OFF }
        policy.set(mode, prefs.getInt(KEY_COUNT, 0))
        player.shuffleModeEnabled = prefs.getBoolean(KEY_SHUFFLE, false)
        player.addListener(this)
        apply()
    }

    /** Called when the repeat or shuffle state shown on screen may have changed. */
    fun addListener(listener: () -> Unit) {
        listeners += listener
    }

    fun removeListener(listener: () -> Unit) {
        listeners -= listener
    }

    fun set(mode: RepeatPolicy.Mode, count: Int) {
        policy.set(mode, count)
        prefs.edit().putInt(KEY_MODE, mode.ordinal).putInt(KEY_COUNT, policy.count).apply()
        apply()
    }

    /** The repeat button: off, then the whole queue, then each song, keeping the count. */
    fun cycle() {
        val next = when (policy.mode) {
            RepeatPolicy.Mode.OFF -> RepeatPolicy.Mode.ALL
            RepeatPolicy.Mode.ALL -> RepeatPolicy.Mode.ONE
            RepeatPolicy.Mode.ONE -> RepeatPolicy.Mode.OFF
        }
        set(next, policy.count)
    }

    var shuffle: Boolean
        get() = player.shuffleModeEnabled
        set(value) {
            player.shuffleModeEnabled = value
            prefs.edit().putBoolean(KEY_SHUFFLE, value).apply()
        }

    /** A new queue started: counting starts over. */
    fun restart() {
        policy.restart()
        lastIndex = player.currentMediaItemIndex
        apply()
    }

    /** Used by the A–B loop to hold the player on one item; null gives control back. */
    fun setOverride(playerMode: Int?) {
        policy.override = playerMode
        apply()
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val index = player.currentMediaItemIndex
        val move = when (reason) {
            Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT -> RepeatPolicy.Move.SAME_AGAIN
            Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ->
                if (lastIndex == player.currentTimeline.getLastWindowIndex(player.shuffleModeEnabled) &&
                    index == player.currentTimeline.getFirstWindowIndex(player.shuffleModeEnabled)
                ) {
                    RepeatPolicy.Move.WRAP
                } else {
                    RepeatPolicy.Move.NEXT
                }
            Player.MEDIA_ITEM_TRANSITION_REASON_SEEK -> RepeatPolicy.Move.JUMP
            else -> null // The queue itself changed; restart() handles a new one.
        }
        lastIndex = index
        if (move != null) policy.onMove(move)
        apply()
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        // Playing again after the counted repeats ended: count from the start.
        if (lastState == Player.STATE_ENDED && playbackState != Player.STATE_ENDED) restart()
        lastState = playbackState
    }

    override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = notifyListeners()

    private fun apply() {
        val mode = policy.playerMode()
        if (player.repeatMode != mode) player.repeatMode = mode
        notifyListeners()
    }

    private fun notifyListeners() = listeners.toList().forEach { it() }

    private companion object {
        const val KEY_MODE = "mode"
        const val KEY_COUNT = "count"
        const val KEY_SHUFFLE = "shuffle"
    }
}
