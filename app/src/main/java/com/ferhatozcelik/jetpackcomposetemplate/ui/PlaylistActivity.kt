package com.ferhatozcelik.jetpackcomposetemplate.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ListView
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.Player
import com.ferhatozcelik.jetpackcomposetemplate.Features
import com.ferhatozcelik.jetpackcomposetemplate.R
import com.ferhatozcelik.jetpackcomposetemplate.playback.PlaybackService
import com.ferhatozcelik.jetpackcomposetemplate.repeat.Entry
import com.ferhatozcelik.jetpackcomposetemplate.repeat.Playlist
import com.ferhatozcelik.jetpackcomposetemplate.repeat.Playlists
import com.ferhatozcelik.jetpackcomposetemplate.repeat.QueueItems

/**
 * Edits a list of entries: a saved playlist (saved on every change) or the queue (played
 * as edited when Play is pressed). Reorder by dragging, pick parts of songs and play counts
 * per row, select rows (in order, or a range) to play or remove them.
 */
class PlaylistActivity : Activity() {

    /** The saved playlist being edited, or null for the queue. */
    private var playlistId: String? = null
    private var name = ""
    private val entries = mutableListOf<Entry>()

    /** Queue only: the list was changed and differs from what plays, until Play. */
    private var edited = false
    private var queueLoaded = false
    private var dragMoved = false

    private lateinit var list: ListView
    private lateinit var adapter: EntryAdapter
    private lateinit var titleView: TextView
    private lateinit var subtitle: TextView
    private lateinit var empty: TextView
    private lateinit var playButton: View
    private lateinit var selection: ListSelection<Int>
    private lateinit var drag: DragReorder
    private var service: PlaybackService? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val service = (binder as PlaybackService.LocalBinder).service
            this@PlaylistActivity.service = service
            service.player.addListener(playerListener)
            if (playlistId == null && !queueLoaded) {
                entries.clear()
                entries += service.queue
                queueLoaded = true
                adapter.notifyDataSetChanged()
                updateHeader()
            }
            updateCurrent()
        }

        override fun onServiceDisconnected(name: ComponentName) {
            service = null
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = updateCurrent()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_playlist)
        playlistId = intent.getStringExtra(EXTRA_ID)
        val id = playlistId
        if (id != null) {
            val playlist = Playlists.get(this, id) ?: return finish()
            name = playlist.name
            entries += playlist.entries
        } else {
            name = getString(R.string.queue_title)
            if (savedInstanceState != null) {
                // Keeps unplayed edits across a rotation.
                entries += Playlists.decode(savedInstanceState.getString(STATE_ENTRIES).orEmpty())
                edited = savedInstanceState.getBoolean(STATE_EDITED)
                queueLoaded = true
            }
        }

        list = findViewById(R.id.list)
        titleView = findViewById(R.id.title)
        subtitle = findViewById(R.id.subtitle)
        empty = findViewById(R.id.empty)
        playButton = findViewById(R.id.play)

        adapter = EntryAdapter(this, entries) { row, position -> drag.start(row, position) }
        list.adapter = adapter
        drag = DragReorder(
            list,
            move = { from, to ->
                entries.add(to, entries.removeAt(from))
                dragMoved = true
                adapter.notifyDataSetChanged()
            },
            onDragging = { position ->
                adapter.dragging = position
                if (position < 0 && dragMoved) {
                    dragMoved = false
                    changed() // Saved once, when the row is dropped
                }
            },
        )

        selection = ListSelection(this, findViewById(R.id.selection_bar), keys = { entries.indices.toList() }) {
            adapter.selecting = selection.isActive
            adapter.notifyDataSetChanged()
        }
        adapter.selectionOrder = { selection.selection.orderOf(it) }
        selection.action(R.id.selection_play) { picked -> play(picked.map { entries[it] }, 0) }
        selection.action(R.id.selection_remove) { picked ->
            picked.sortedDescending().forEach { entries.removeAt(it) }
            changed()
        }
        if (Features.PLAYLISTS) {
            selection.action(R.id.selection_add) { picked ->
                PlaylistDialogs.addToPlaylist(this, picked.map { entries[it] }, exceptId = playlistId)
            }
        }

        list.setOnItemClickListener { _, view, position, _ ->
            if (selection.isActive) selection.toggle(position) else showRowMenu(view, position)
        }
        list.setOnItemLongClickListener { _, _, position, _ ->
            if (Features.SELECTION) selection.toggle(position)
            Features.SELECTION
        }

        findViewById<View>(R.id.back).setOnClickListener { finish() }
        findViewById<View>(R.id.menu).setOnClickListener { showMenu(it) }
        titleView.setOnClickListener { if (playlistId != null) rename() }
        playButton.setOnClickListener { if (entries.isNotEmpty()) play(entries.toList(), 0) }
        empty.setText(if (playlistId == null) R.string.queue_empty else R.string.playlist_empty)

        val bar = findViewById<View>(R.id.bar)
        val selectionBar = findViewById<View>(R.id.selection_bar)
        val gutter = (16 * resources.displayMetrics.density).toInt()
        findViewById<View>(R.id.playlist_root).setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            bar.setPadding(bars.left + gutter / 2, bars.top, bars.right + gutter / 2, 0)
            list.setPadding(bars.left + gutter, gutter / 2, bars.right + gutter, bars.bottom + gutter * 6)
            (playButton.layoutParams as FrameLayout.LayoutParams).apply {
                rightMargin = bars.right + gutter
                bottomMargin = bars.bottom + gutter
                playButton.layoutParams = this
            }
            (selectionBar.layoutParams as FrameLayout.LayoutParams).apply {
                topMargin = bars.top + gutter / 2
                leftMargin = bars.left + gutter / 2
                rightMargin = bars.right + gutter / 2
                selectionBar.layoutParams = this
            }
            WindowInsets.CONSUMED
        }
        updateHeader()
    }

    override fun onStart() {
        super.onStart()
        bindService(Intent(this, PlaybackService::class.java), connection, BIND_AUTO_CREATE)
    }

    override fun onStop() {
        service?.player?.removeListener(playerListener)
        unbindService(connection)
        service = null
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (playlistId == null) {
            outState.putString(STATE_ENTRIES, Playlists.encode(entries))
            outState.putBoolean(STATE_EDITED, edited)
        }
    }

    private fun play(toPlay: List<Entry>, index: Int) {
        val service = service ?: return
        service.play(toPlay, index)
        if (toPlay == entries) edited = false
        updateHeader()
        updateCurrent()
    }

    /** Tap on a row. */
    private fun showRowMenu(anchor: View, position: Int) {
        val entry = entries[position]
        val menu = PopupMenu(this, anchor)
        menu.menu.add(0, ROW_PLAY, 0, R.string.play_from_here)
        menu.menu.add(0, ROW_EDIT, 1, R.string.edit_part)
        menu.menu.add(0, ROW_ADD_PART, 2, R.string.add_part)
        if (position > 0) menu.menu.add(0, ROW_UP, 3, R.string.move_up)
        if (position < entries.size - 1) menu.menu.add(0, ROW_DOWN, 4, R.string.move_down)
        menu.menu.add(0, ROW_REMOVE, 5, R.string.remove)
        menu.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                ROW_PLAY -> play(entries.toList(), position)
                ROW_EDIT -> PartDialog.show(this, R.string.edit_part, entry, positionIn(entry)) {
                    entries[position] = it
                    changed()
                }
                ROW_ADD_PART -> PartDialog.show(this, R.string.add_part, Entry.of(entry.uri, entry.title, entry.artist), positionIn(entry)) {
                    entries.add(position + 1, it)
                    changed()
                }
                ROW_UP -> {
                    entries.add(position - 1, entries.removeAt(position))
                    changed()
                }
                ROW_DOWN -> {
                    entries.add(position + 1, entries.removeAt(position))
                    changed()
                }
                ROW_REMOVE -> {
                    entries.removeAt(position)
                    changed()
                }
            }
            true
        }
        menu.show()
    }

    /** The overflow menu. */
    private fun showMenu(anchor: View) {
        val saved = playlistId != null
        val menu = PopupMenu(this, anchor)
        if (saved) menu.menu.add(0, MENU_RENAME, 0, R.string.rename)
        if (!saved && Features.PLAYLISTS) menu.menu.add(0, MENU_SAVE, 0, R.string.save_as_playlist)
        if (Features.PLAYLISTS) menu.menu.add(0, MENU_ADD, 1, R.string.add_all_to_playlist)
        menu.menu.add(0, MENU_SHUFFLE, 2, R.string.shuffle_order)
        menu.menu.add(0, MENU_REVERSE, 3, R.string.reverse_order)
        menu.menu.add(0, MENU_RESET, 4, R.string.reset_parts)
        if (saved) menu.menu.add(0, MENU_DELETE, 5, R.string.delete_playlist)
        menu.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                MENU_RENAME -> rename()
                MENU_SAVE -> PlaylistDialogs.askName(this, R.string.save_as_playlist, "") { newName ->
                    Playlists.create(this, newName, entries.toList())
                    Toast.makeText(this, getString(R.string.saved_as, newName), Toast.LENGTH_SHORT).show()
                }
                MENU_ADD -> PlaylistDialogs.addToPlaylist(this, entries.toList(), exceptId = playlistId)
                MENU_SHUFFLE -> {
                    entries.shuffle()
                    changed()
                }
                MENU_REVERSE -> {
                    entries.reverse()
                    changed()
                }
                MENU_RESET -> {
                    entries.replaceAll { Entry.of(it.uri, it.title, it.artist) }
                    changed()
                }
                MENU_DELETE -> confirmDelete()
            }
            true
        }
        menu.show()
    }

    private fun rename() {
        PlaylistDialogs.askName(this, R.string.rename, name) { newName ->
            name = newName
            changed()
        }
    }

    private fun confirmDelete() {
        val id = playlistId ?: return
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.delete_playlist_title, name))
            .setPositiveButton(R.string.delete) { _, _ ->
                Playlists.delete(this, id)
                finish()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** Where [entry]'s song is playing now, from the start of the file, or null. */
    private fun positionIn(entry: Entry): () -> Long? = {
        val player = service?.player
        val item = player?.currentMediaItem
        if (player != null && item?.localConfiguration?.uri?.toString() == entry.uri) {
            QueueItems.clipStartMs(item) + player.currentPosition
        } else {
            null
        }
    }

    /** After any edit: selection indices are stale, the list is saved or marked edited. */
    private fun changed() {
        selection.clear()
        val id = playlistId
        if (id != null) Playlists.save(this, Playlist(id, name, entries.toList())) else edited = true
        adapter.notifyDataSetChanged()
        updateHeader()
        updateCurrent()
    }

    private fun updateHeader() {
        titleView.text = name
        val count = resources.getQuantityString(R.plurals.entry_count, entries.size, entries.size)
        subtitle.text = if (playlistId == null && edited) getString(R.string.queue_edited, count) else count
        empty.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE
        playButton.isEnabled = entries.isNotEmpty()
        playButton.alpha = if (entries.isEmpty()) 0.38f else 1f
    }

    /** Highlights the playing entry, when this list is what plays. */
    private fun updateCurrent() {
        val service = service
        adapter.current = if (service != null && service.queue == entries) {
            QueueItems.entryIndexOf(service.player.currentMediaItem)
        } else {
            -1
        }
    }

    companion object {
        const val EXTRA_ID = "playlist"
        private const val STATE_ENTRIES = "entries"
        private const val STATE_EDITED = "edited"

        private const val ROW_PLAY = 1
        private const val ROW_EDIT = 2
        private const val ROW_ADD_PART = 3
        private const val ROW_UP = 4
        private const val ROW_DOWN = 5
        private const val ROW_REMOVE = 6

        private const val MENU_RENAME = 11
        private const val MENU_SAVE = 12
        private const val MENU_ADD = 13
        private const val MENU_SHUFFLE = 14
        private const val MENU_REVERSE = 15
        private const val MENU_RESET = 16
        private const val MENU_DELETE = 17
    }
}
