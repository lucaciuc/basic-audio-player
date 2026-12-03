package com.ferhatozcelik.jetpackcomposetemplate.ui

import android.view.View
import android.widget.Toast
import com.ferhatozcelik.jetpackcomposetemplate.Features
import com.ferhatozcelik.jetpackcomposetemplate.R
import com.ferhatozcelik.jetpackcomposetemplate.playback.PlaybackService
import com.ferhatozcelik.jetpackcomposetemplate.repeat.AbLoop
import com.ferhatozcelik.jetpackcomposetemplate.repeat.Entry
import com.ferhatozcelik.jetpackcomposetemplate.repeat.RepeatPolicy

/**
 * The row of small buttons on the player card: shuffle, repeat, A–B and the queue. Each is
 * shown only if its feature is on (see [Features]).
 */
class RepeatControls(
    root: View,
    private val openQueue: () -> Unit,
    private val addToPlaylist: (Entry) -> Unit,
) {
    private val context = root.context
    private val shuffle: ToggleChip = root.findViewById(R.id.shuffle)
    private val repeat: ToggleChip = root.findViewById(R.id.repeat)
    private val ab: ToggleChip = root.findViewById(R.id.ab_loop)
    private val queue: ToggleChip = root.findViewById(R.id.queue)
    private var service: PlaybackService? = null
    private val refresh: () -> Unit = { render() }

    init {
        shuffle.visibility = if (Features.SHUFFLE) View.VISIBLE else View.GONE
        repeat.visibility = if (Features.REPEAT) View.VISIBLE else View.GONE
        ab.visibility = if (Features.AB_LOOP) View.VISIBLE else View.GONE
        queue.visibility = if (Features.PLAYLISTS) View.VISIBLE else View.GONE
        root.findViewById<View>(R.id.repeat_row).visibility =
            if (Features.SHUFFLE || Features.REPEAT || Features.AB_LOOP || Features.PLAYLISTS) View.VISIBLE else View.GONE

        shuffle.setIcon(R.drawable.ic_shuffle)
        shuffle.contentDescription = context.getString(R.string.shuffle)
        queue.setIcon(R.drawable.ic_queue_music)
        queue.contentDescription = context.getString(R.string.queue)

        shuffle.setOnClickListener { service?.repeat?.let { it.shuffle = !it.shuffle } }
        repeat.setOnClickListener { service?.repeat?.cycle() }
        repeat.setOnLongClickListener {
            service?.let { RepeatDialog.show(context, it.repeat) }
            true
        }
        ab.setOnClickListener { service?.abLoop?.press() }
        ab.setOnLongClickListener {
            saveLoopedPart()
            true
        }
        queue.setOnClickListener { openQueue() }
    }

    fun attach(service: PlaybackService) {
        this.service = service
        service.repeat.addListener(refresh)
        service.abLoop.addListener(refresh)
        render()
    }

    fun detach() {
        service?.repeat?.removeListener(refresh)
        service?.abLoop?.removeListener(refresh)
        service = null
    }

    /** Long-press on A–B while looping: keep that part in a playlist. */
    private fun saveLoopedPart() {
        val service = service ?: return
        val looping = service.abLoop.state as? AbLoop.State.Looping
        if (!Features.PLAYLISTS || looping == null) {
            Toast.makeText(context, R.string.ab_hint, Toast.LENGTH_LONG).show()
            return
        }
        val item = looping.original
        val uri = item.localConfiguration?.uri ?: return
        val metadata = service.player.mediaMetadata
        addToPlaylist(
            Entry.of(
                uri = uri.toString(),
                title = metadata.title?.toString() ?: item.mediaMetadata.title?.toString() ?: uri.lastPathSegment.orEmpty(),
                artist = metadata.artist?.toString(),
                part = looping.part,
            ),
        )
    }

    private fun render() {
        val service = service ?: return
        val policy = service.repeat.policy

        shuffle.setOn(service.repeat.shuffle)

        repeat.setIcon(if (policy.mode == RepeatPolicy.Mode.ONE) R.drawable.ic_repeat_one else R.drawable.ic_repeat)
        repeat.setOn(policy.mode != RepeatPolicy.Mode.OFF)
        val counted = policy.mode != RepeatPolicy.Mode.OFF && policy.count > 0
        repeat.text = if (counted) context.getString(R.string.repeat_progress, policy.progress.coerceAtMost(policy.count), policy.count) else ""
        repeat.compoundDrawablePadding = if (counted) (4 * context.resources.displayMetrics.density).toInt() else 0
        repeat.contentDescription = context.getString(
            when (policy.mode) {
                RepeatPolicy.Mode.OFF -> R.string.repeat_off
                RepeatPolicy.Mode.ALL -> R.string.repeat_all
                RepeatPolicy.Mode.ONE -> R.string.repeat_one
            },
        )

        val state = service.abLoop.state
        ab.text = context.getString(if (state is AbLoop.State.Marked) R.string.ab_marked else R.string.ab)
        ab.setOn(state != AbLoop.State.Off)
        ab.contentDescription = context.getString(
            when (state) {
                AbLoop.State.Off -> R.string.ab_description_off
                is AbLoop.State.Marked -> R.string.ab_description_marked
                is AbLoop.State.Looping -> R.string.ab_description_looping
            },
        )
    }
}
