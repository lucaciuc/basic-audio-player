package com.ferhatozcelik.jetpackcomposetemplate.ui

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.IBinder
import android.provider.MediaStore
import android.provider.Settings
import android.widget.PopupMenu
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import com.ferhatozcelik.jetpackcomposetemplate.Features
import com.ferhatozcelik.jetpackcomposetemplate.R
import com.ferhatozcelik.jetpackcomposetemplate.library.FolderStore
import com.ferhatozcelik.jetpackcomposetemplate.library.FileTagWriter
import com.ferhatozcelik.jetpackcomposetemplate.library.Library
import com.ferhatozcelik.jetpackcomposetemplate.library.Search
import com.ferhatozcelik.jetpackcomposetemplate.library.SongEdits
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.write.TagChanges
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.write.TagWriter
import com.ferhatozcelik.jetpackcomposetemplate.library.SortKey
import com.ferhatozcelik.jetpackcomposetemplate.library.SortOrder
import com.ferhatozcelik.jetpackcomposetemplate.library.Sorting
import com.ferhatozcelik.jetpackcomposetemplate.library.TagCache
import com.ferhatozcelik.jetpackcomposetemplate.library.TagScanner
import com.ferhatozcelik.jetpackcomposetemplate.library.Track
import com.ferhatozcelik.jetpackcomposetemplate.playback.PlaybackService
import java.text.Collator
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The library and the player card, built from plain Android views: no UI toolkit is loaded
 * beyond what the system already has in memory.
 */
class MainActivity : Activity() {

    private lateinit var io: ExecutorService
    private lateinit var list: ListView
    private lateinit var adapter: TrackAdapter
    private lateinit var count: TextView
    private lateinit var permission: View
    private lateinit var permissionButton: Button
    private lateinit var card: View
    private lateinit var nowPlaying: NowPlayingCard
    private lateinit var repeatControls: RepeatControls
    private lateinit var volumeControls: VolumeControls
    private lateinit var selection: ListSelection<String>
    private lateinit var folders: FolderStore
    private lateinit var scanner: TagScanner
    private lateinit var searchBar: SearchBar
    private lateinit var header: View

    /** Read by the tag scanner's thread too. */
    @Volatile
    private var sortOrder = SortOrder()

    private var service: PlaybackService? = null

    /** The library before the listener's edits (Android's index plus the files' own tags). */
    private var unedited: List<Track> = emptyList()

    /** The whole library as shown: edited and sorted. */
    private var allTracks: List<Track> = emptyList()

    /** The rows on screen: [allTracks], or what the search found. */
    private var tracks: List<Track>? = null
    private var query = ""
    private var topInset = 0
    private var pendingWrite: List<Pair<Track, TagChanges>> = emptyList()
    private var loading = false
    private var askedForPermission = false
    private var permissionBlocked = false
    private var bottomInset = 0
    private var pendingOpen: Uri? = null // A file from "Open with", until the service connects

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val service = (binder as PlaybackService.LocalBinder).service
            this@MainActivity.service = service
            service.player.addListener(errorListener)
            nowPlaying.attach(service.player)
            repeatControls.attach(service)
            volumeControls.attach(service)
            playPendingOpen()
        }

        override fun onServiceDisconnected(name: ComponentName) {
            nowPlaying.detach()
            repeatControls.detach()
            volumeControls.detach()
            service = null
        }
    }

    private val errorListener = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            val message = error.cause?.message ?: error.localizedMessage
            Toast.makeText(this@MainActivity, getString(R.string.playback_error, message), Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        volumeControlStream = AudioManager.STREAM_MUSIC // Volume keys set the music volume here, even when paused
        io = Executors.newSingleThreadExecutor()
        folders = FolderStore(this)
        scanner = TagScanner(this)
        if (Features.SORTING) sortOrder = loadSortOrder()
        askedForPermission = savedInstanceState?.getBoolean(STATE_ASKED) ?: false
        // Not after a rotation or process restart: the file was already opened then.
        if (savedInstanceState == null) pendingOpen = viewedUri(intent)

        list = findViewById(R.id.list)
        permission = findViewById(R.id.permission)
        permissionButton = findViewById(R.id.permission_button)
        card = findViewById(R.id.now_playing)

        header = layoutInflater.inflate(R.layout.header_library, list, false)
        count = header.findViewById(R.id.count)
        header.findViewById<View>(R.id.folders).setOnClickListener { showFolders() }
        header.findViewById<View>(R.id.playlists).apply {
            visibility = if (Features.PLAYLISTS) View.VISIBLE else View.GONE
            setOnClickListener { PlaylistDialogs.showPlaylists(this@MainActivity) }
        }
        header.findViewById<View>(R.id.sort).apply {
            visibility = if (Features.SORTING) View.VISIBLE else View.GONE
            setOnClickListener { SortDialog.show(this@MainActivity, sortOrder, ::setSortOrder) }
        }
        header.findViewById<View>(R.id.info).setOnClickListener { startActivity(Intent(this, InfoActivity::class.java)) }
        val searchView = findViewById<View>(R.id.search_bar)
        searchBar = SearchBar(this, searchView, onQuery = { text -> setQuery(text) }, onShownOrHidden = { updateHeaderPadding() })
        searchView.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) updateHeaderPadding()
        }
        header.findViewById<View>(R.id.search_open).apply {
            visibility = if (Features.SEARCH) View.VISIBLE else View.GONE
            setOnClickListener { searchBar.open() }
        }
        list.addHeaderView(header, null, false)
        adapter = TrackAdapter(this)
        if (Features.SORTING) adapter.sortKey = sortOrder.key
        list.adapter = adapter
        list.setOnItemClickListener { _, _, position, _ ->
            val all = tracks ?: return@setOnItemClickListener
            val index = position - list.headerViewsCount
            if (selection.isActive) selection.toggle(all[index].id) else service?.play(all, index)
        }

        // Long-press starts picking songs; the order they're picked in is the order they play.
        // Selected songs stay selected while the search changes what's on screen.
        selection = ListSelection(this, findViewById(R.id.selection_bar), keys = { tracks.orEmpty().map { it.id } }) {
            adapter.notifyDataSetChanged()
        }
        if (Features.SELECTION) {
            adapter.selectionOrder = { selection.selection.orderOf(it.id) }
            list.setOnItemLongClickListener { _, _, position, _ ->
                val all = tracks ?: return@setOnItemLongClickListener false
                selection.toggle(all[position - list.headerViewsCount].id)
                true
            }
            selection.action(R.id.selection_play) { ids -> service?.play(tracksFor(ids), 0) }
            if (Features.PLAYLISTS) {
                selection.action(R.id.selection_add) { ids ->
                    PlaylistDialogs.addToPlaylist(this, tracksFor(ids).map { it.toEntry() })
                }
            }
            if (Features.EDIT_TAGS || Features.LABELS || Features.TRACK_DETAILS) {
                selection.action(R.id.selection_more, clears = false) { ids -> showSelectionMenu(ids) }
            }
        }

        nowPlaying = NowPlayingCard(card, io)
        volumeControls = VolumeControls(card, io)
        repeatControls = RepeatControls(
            card,
            openQueue = { PlaylistDialogs.open(this, null) },
            addToPlaylist = { entry -> PlaylistDialogs.addToPlaylist(this, listOf(entry)) },
        )
        if (Features.TRACK_DETAILS) nowPlaying.onDetails = ::showPlayingDetails
        nowPlaying.onChanged = { id ->
            adapter.currentId = id
            updateListPadding()
        }
        card.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) updateListPadding()
        }

        permissionButton.setOnClickListener {
            if (permissionBlocked) {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            } else {
                requestPermissions(arrayOf(AUDIO_PERMISSION), REQUEST_AUDIO)
            }
        }

        // Edge to edge: the list scrolls under the status bar, the card sits above the navigation bar.
        val root = findViewById<View>(R.id.root)
        val selectionBar = findViewById<View>(R.id.selection_bar)
        root.setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val gutter = (16 * resources.displayMetrics.density).toInt()
            topInset = bars.top
            updateHeaderPadding()
            (searchView.layoutParams as FrameLayout.LayoutParams).apply {
                topMargin = bars.top + gutter / 2
                leftMargin = bars.left + gutter / 2
                rightMargin = bars.right + gutter / 2
                searchView.layoutParams = this
            }
            list.setPadding(bars.left + gutter, 0, bars.right + gutter, list.paddingBottom)
            permission.setPadding(bars.left + gutter * 2, bars.top, bars.right + gutter * 2, bars.bottom)
            (card.layoutParams as FrameLayout.LayoutParams).apply {
                leftMargin = bars.left + gutter * 3 / 4
                rightMargin = bars.right + gutter * 3 / 4
                bottomMargin = bars.bottom + gutter / 2
                card.layoutParams = this
            }
            (selectionBar.layoutParams as FrameLayout.LayoutParams).apply {
                topMargin = bars.top + gutter / 2
                leftMargin = bars.left + gutter / 2
                rightMargin = bars.right + gutter / 2
                selectionBar.layoutParams = this
            }
            bottomInset = bars.bottom
            updateListPadding()
            WindowInsets.CONSUMED
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewedUri(intent)?.let {
            pendingOpen = it
            playPendingOpen()
        }
    }

    private fun viewedUri(intent: Intent?): Uri? = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.data

    /**
     * Plays the file from "Open with" on its own. Android lets this app read it for as long as
     * the app's task lives; swiping the app away from Recents can end that, and playback of the
     * file stops with an error then.
     */
    private fun playPendingOpen() {
        val uri = pendingOpen ?: return
        if (service == null) return
        pendingOpen = null
        io.execute {
            val track = Library.single(this, uri)
            runOnUiThread { if (!isDestroyed) this.service?.play(listOf(track), 0) }
        }
    }

    override fun onStart() {
        super.onStart()
        bindService(Intent(this, PlaybackService::class.java), connection, BIND_AUTO_CREATE)
        // On every start: catches a permission granted in Settings and files added meanwhile.
        if (hasAudioPermission()) {
            showPermissionRequest(false)
            loadLibrary()
        } else {
            showPermissionRequest(true)
            if (!askedForPermission) {
                askedForPermission = true
                requestPermissions(arrayOf(AUDIO_PERMISSION), REQUEST_AUDIO)
            }
        }
    }

    override fun onStop() {
        service?.player?.removeListener(errorListener)
        nowPlaying.detach()
        repeatControls.detach()
        volumeControls.detach()
        scanner.cancel() // Carries on from where it stopped next time
        unbindService(connection)
        service = null
        super.onStop()
    }

    override fun onDestroy() {
        io.shutdownNow()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_ASKED, askedForPermission)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (requestCode != REQUEST_AUDIO) return
        val granted = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        // After "Don't allow" twice Android stops showing the dialog; only Settings can help then.
        permissionBlocked = !granted && !shouldShowRequestPermissionRationale(AUDIO_PERMISSION)
        showPermissionRequest(!granted)
        if (granted) loadLibrary()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == REQUEST_WRITE) {
            val items = pendingWrite
            pendingWrite = emptyList()
            if (resultCode == RESULT_OK) {
                runWrite(items)
            } else {
                Toast.makeText(this, R.string.write_denied, Toast.LENGTH_LONG).show()
                runWrite(items.filter { !it.first.isIndexed }) // Files in added folders don't need asking
            }
            return
        }
        if (requestCode != REQUEST_FOLDER || resultCode != RESULT_OK) return
        val tree = data?.data ?: return
        runCatching { folders.add(tree) }
            .onSuccess { loadLibrary(force = true) }
            .onFailure { Toast.makeText(this, R.string.folder_error, Toast.LENGTH_LONG).show() }
    }

    private fun hasAudioPermission() = checkSelfPermission(AUDIO_PERMISSION) == PackageManager.PERMISSION_GRANTED

    private fun showPermissionRequest(show: Boolean) {
        permission.visibility = if (show) View.VISIBLE else View.GONE
        list.visibility = if (show) View.GONE else View.VISIBLE
        permissionButton.setText(if (permissionBlocked) R.string.permission_settings else R.string.permission_allow)
    }

    private fun loadLibrary(force: Boolean = false) {
        if (loading && !force) return
        loading = true
        io.execute {
            val cache = if (Features.FILE_TAGS) TagCache.load(this) else HashMap<String, TagCache.Item>()
            val base = Library.load(this, cache)
            val shown = present(base)
            runOnUiThread {
                loading = false
                if (isDestroyed) return@runOnUiThread
                unedited = base
                showLibrary(shown)
                if (Features.FILE_TAGS) {
                    scanner.start(base, cache, ::present) { updatedBase, updatedShown ->
                        if (isDestroyed) return@start
                        unedited = updatedBase
                        showLibrary(updatedShown)
                    }
                }
            }
        }
    }

    /** The library as shown: the listener's edits applied, then sorted. Any thread. */
    private fun present(base: List<Track>): List<Track> {
        val edited = if (Features.EDIT_TAGS || Features.LABELS) SongEdits.apply(base, SongEdits.all(this)) else base
        return sorted(edited)
    }

    /** Shows a new library: the search, if any, runs again over it. */
    private fun showLibrary(shown: List<Track>) {
        allTracks = shown
        selection.retain(shown.map { it.id })
        if (Features.LABELS) searchBar.setLabels(SongEdits.labels(this))
        applySearch()
    }

    /** Re-applies the edits (after the listener changed some) and shows the result. */
    private fun refreshEdits() {
        val base = unedited
        io.execute {
            val shown = present(base)
            runOnUiThread { if (!isDestroyed) showLibrary(shown) }
        }
    }

    private fun setQuery(text: String) {
        if (text == query) return
        query = text
        applySearch()
        list.setSelection(0)
    }

    private fun applySearch() {
        val all = allTracks
        val q = query
        if (q.isBlank()) return showRows(all)
        io.execute {
            val found = Search.filter(all, q)
            runOnUiThread { if (!isDestroyed && query == q && allTracks === all) showRows(found) }
        }
    }

    private fun showRows(rows: List<Track>) {
        tracks = rows
        adapter.tracks = rows
        updateCount()
    }

    private fun updateCount() {
        val shown = tracks.orEmpty()
        val songs = resources.getQuantityString(R.plurals.song_count, allTracks.size, allTracks.size)
        val total = if (query.isBlank()) songs else getString(R.string.search_count, shown.size, songs)
        count.text = when {
            allTracks.isEmpty() -> getString(R.string.no_music)
            !Features.SORTING -> total
            else -> getString(
                if (sortOrder.reversed) R.string.sorted_by_reversed else R.string.sorted_by,
                total,
                getString(SortDialog.label(sortOrder.key)),
            )
        }
    }

    /** Room at the top of the list for the status bar, and for the search bar while it's open. */
    private fun updateHeaderPadding() {
        val density = resources.displayMetrics.density
        val searchView = findViewById<View>(R.id.search_bar)
        val top = if (searchBar.isOpen) topInset + searchView.height + (24 * density).toInt() else topInset + (48 * density).toInt()
        if (header.paddingTop != top) header.setPadding(header.paddingLeft, top, header.paddingRight, header.paddingBottom)
    }

    /** The menu behind ⋮ while songs are selected: edit, details. */
    private fun showSelectionMenu(ids: List<String>) {
        val picked = tracksFor(ids)
        val menu = PopupMenu(this, findViewById(R.id.selection_more))
        if (Features.EDIT_TAGS || Features.LABELS) {
            menu.menu.add(0, MENU_EDIT, 0, if (Features.EDIT_TAGS) R.string.edit_tags else R.string.edit_labels_only)
        }
        if (Features.TRACK_DETAILS) menu.menu.add(0, MENU_DETAILS, 1, R.string.song_details).isEnabled = picked.size == 1
        menu.setOnMenuItemClickListener { item ->
            selection.clear()
            when (item.itemId) {
                MENU_EDIT -> editTags(picked)
                MENU_DETAILS -> showDetails(picked.first())
            }
            true
        }
        menu.show()
    }

    private fun showDetails(track: Track) {
        val edit: (() -> Unit)? = if (Features.EDIT_TAGS || Features.LABELS) ({ editTags(listOf(track)) }) else null
        TrackDetails.show(this, track, edit)
    }

    /** Edits [picked]'s tags and labels; saves them in the app, and writes the files if asked. */
    private fun editTags(picked: List<Track>) {
        if (picked.isEmpty()) return
        val labels = SongEdits.labels(this).map { it.first }
        EditTagsDialog.show(this, picked, SongEdits.all(this), labels) { changes, write ->
            io.execute {
                SongEdits.put(this, changes)
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    refreshEdits()
                    if (write.isNotEmpty()) writeToFiles(write)
                }
            }
        }
    }

    /** Files Android indexed need the listener's OK (one system dialog for all of them); files in added folders don't. */
    private fun writeToFiles(items: List<Pair<Track, TagChanges>>) {
        val indexed = items.filter { it.first.isIndexed }.map { it.first.uri }
        if (indexed.isEmpty()) return runWrite(items)
        pendingWrite = items
        val request = MediaStore.createWriteRequest(contentResolver, indexed)
        @Suppress("DEPRECATION")
        startIntentSenderForResult(request.intentSender, REQUEST_WRITE, null, 0, 0, 0)
    }

    private fun runWrite(items: List<Pair<Track, TagChanges>>) {
        if (items.isEmpty()) return
        Toast.makeText(this, resources.getQuantityString(R.plurals.writing_tags, items.size, items.size), Toast.LENGTH_SHORT).show()
        io.execute {
            val results = items.map { (track, changes) -> FileTagWriter.write(this, track, changes) }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                val messages = listOf(
                    TagWriter.Result.WRITTEN to R.plurals.tags_written,
                    TagWriter.Result.UNSUPPORTED to R.plurals.tags_unsupported,
                    TagWriter.Result.NO_ACCESS to R.plurals.tags_no_access,
                    TagWriter.Result.FAILED to R.plurals.tags_failed,
                ).mapNotNull { (result, text) ->
                    val n = results.count { it == result }
                    if (n == 0) null else resources.getQuantityString(text, n, n)
                }
                Toast.makeText(this, messages.joinToString("\n"), Toast.LENGTH_LONG).show()
                loadLibrary(force = true)
            }
        }
    }

    /** [list] in the chosen order (by title when sorting is switched off). Any thread. */
    private fun sorted(list: List<Track>): List<Track> =
        list.sortedWith(Sorting.comparator(if (Features.SORTING) sortOrder else SortOrder(), Collator.getInstance()))

    private fun setSortOrder(order: SortOrder) {
        sortOrder = order
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putString(PREF_SORT, order.key.name)
            .putBoolean(PREF_REVERSED, order.reversed)
            .apply()
        adapter.sortKey = order.key
        updateCount()
        refreshEdits()
    }

    private fun loadSortOrder(): SortOrder {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val key = SortKey.entries.firstOrNull { it.name == prefs.getString(PREF_SORT, null) } ?: SortKey.TITLE
        return SortOrder(key, prefs.getBoolean(PREF_REVERSED, false))
    }

    /** The playing song's details: from the library, or read from the file if it isn't in it. */
    private fun showPlayingDetails() {
        val id = adapter.currentId ?: return
        allTracks.firstOrNull { it.id == id }?.let { return showDetails(it) }
        io.execute {
            val track = Library.describe(this, Uri.parse(id))
            runOnUiThread { if (!isDestroyed) TrackDetails.show(this, track) }
        }
    }

    /** The picked songs, in pick order. */
    private fun tracksFor(ids: List<String>): List<Track> {
        val byId = allTracks.associateBy { it.id }
        return ids.mapNotNull { byId[it] }
    }

    private fun showFolders() {
        val added = folders.folders()
        val builder = AlertDialog.Builder(this)
            .setTitle(R.string.folders)
            .setPositiveButton(R.string.add_folder) { _, _ ->
                @Suppress("DEPRECATION")
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQUEST_FOLDER)
            }
            .setNegativeButton(R.string.close, null)
        if (added.isEmpty()) {
            builder.setMessage(R.string.folders_empty)
        } else {
            builder.setItems(added.map(FolderStore::label).toTypedArray()) { _, which -> confirmRemove(added[which]) }
        }
        builder.show()
    }

    private fun confirmRemove(tree: Uri) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.remove_folder_title, FolderStore.label(tree)))
            .setMessage(R.string.remove_folder_body)
            .setPositiveButton(R.string.remove) { _, _ ->
                folders.remove(tree)
                loadLibrary(force = true)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** Keeps the last rows reachable above the card (or the navigation bar without it). */
    private fun updateListPadding() {
        val gutter = (16 * resources.displayMetrics.density).toInt()
        val bottom = if (card.visibility == View.VISIBLE && card.height > 0) {
            card.height + (card.layoutParams as FrameLayout.LayoutParams).bottomMargin + gutter / 2
        } else {
            bottomInset + gutter
        }
        if (list.paddingBottom != bottom) list.setPadding(list.paddingLeft, list.paddingTop, list.paddingRight, bottom)
    }

    private companion object {
        const val REQUEST_WRITE = 3
        const val MENU_EDIT = 1
        const val MENU_DETAILS = 2
        const val PREFS = "library"
        const val PREF_SORT = "sort"
        const val PREF_REVERSED = "sort_reversed"
        const val AUDIO_PERMISSION = Manifest.permission.READ_MEDIA_AUDIO
        const val REQUEST_AUDIO = 1
        const val REQUEST_FOLDER = 2
        const val STATE_ASKED = "askedForPermission"
    }
}
