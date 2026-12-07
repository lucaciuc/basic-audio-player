package com.ferhatozcelik.jetpackcomposetemplate.ui

import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Outline
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import com.ferhatozcelik.jetpackcomposetemplate.R
import java.util.concurrent.Executor

/**
 * The docked player card: artwork, title, wavy seek bar and buttons. Mirrors the player
 * through one listener and only touches the views that changed.
 */
@OptIn(UnstableApi::class)
class NowPlayingCard(private val root: View, private val background: Executor) {

    /** Called when the playing song changes (its track id, the file's URI) or the card shows or hides. */
    var onChanged: ((currentId: String?) -> Unit)? = null

    /** Called when the artwork or the title is tapped (to show the song's details). */
    var onDetails: (() -> Unit)? = null

    private val artwork: ImageView = root.findViewById(R.id.artwork)
    private val title: TextView = root.findViewById(R.id.title)
    private val artist: TextView = root.findViewById(R.id.artist)
    private val playPause: PlayPauseButton = root.findViewById(R.id.play_pause)
    private val seekBar: WaveSeekBar = root.findViewById(R.id.seek_bar)
    private val elapsed: TextView = root.findViewById(R.id.elapsed)
    private val duration: TextView = root.findViewById(R.id.duration)
    private val unknownArtist = root.context.getString(R.string.unknown_artist)
    private val artPx = (56 * root.resources.displayMetrics.density).toInt()
    private val main = Handler(Looper.getMainLooper())

    private var player: Player? = null
    private var currentId: String? = null
    private var artBytes: ByteArray? = null
    private var elapsedSecond = -1L

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = sync(player)
    }

    init {
        val radius = 16 * root.resources.displayMetrics.density
        artwork.clipToOutline = true
        artwork.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, radius)
        }
        playPause.setOnClickListener { Util.handlePlayPauseButtonAction(player) }
        val details = View.OnClickListener { onDetails?.invoke() }
        artwork.setOnClickListener(details)
        root.findViewById<View>(R.id.track_text).setOnClickListener(details)
        root.findViewById<View>(R.id.previous).setOnClickListener { player?.seekToPrevious() }
        root.findViewById<View>(R.id.next).setOnClickListener { player?.seekToNext() }
        seekBar.positionProvider = { player?.currentPosition ?: 0L }
        seekBar.onSeek = { fraction ->
            player?.let { p ->
                val total = p.duration
                if (total != C.TIME_UNSET) p.seekTo((fraction * total).toLong())
            }
        }
        seekBar.onPositionDrawn = { position ->
            // The label changes once a second; setting the text every frame would relayout.
            val second = position / 1000
            if (second != elapsedSecond) {
                elapsedSecond = second
                elapsed.text = formatTime(position)
            }
        }
    }

    fun attach(player: Player) {
        this.player = player
        player.addListener(listener)
        sync(player)
    }

    fun detach() {
        player?.removeListener(listener)
        player = null
        seekBar.setPlaying(false)
    }

    private fun sync(player: Player) {
        val id = player.currentMediaItem?.localConfiguration?.uri?.toString()
        root.visibility = if (id != null) View.VISIBLE else View.GONE
        if (id != currentId) {
            currentId = id
            onChanged?.invoke(id)
        }
        val metadata = player.mediaMetadata
        title.text = metadata.title
        artist.text = metadata.artist ?: unknownArtist
        playPause.setShowPlay(Util.shouldShowPlayButton(player))
        seekBar.setPlaying(player.isPlaying)
        val total = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
        if (total != seekBar.durationMs) {
            seekBar.durationMs = total
            duration.text = formatTime(total)
        }
        seekBar.invalidate() // Draws the new position after a seek or pause.
        showArtwork(metadata.artworkData)
    }

    private fun showArtwork(bytes: ByteArray?) {
        if (bytes contentEquals artBytes) return
        artBytes = bytes
        if (bytes == null) {
            showPlaceholder()
            return
        }
        background.execute {
            val bitmap = Artwork.decode(bytes, artPx)
            main.post { if (artBytes === bytes) showBitmap(bitmap) }
        }
    }

    private fun showBitmap(bitmap: Bitmap?) {
        if (bitmap == null) return showPlaceholder()
        artwork.setImageBitmap(bitmap)
        artwork.imageTintList = null // The placeholder's tint would paint over the whole picture
        artwork.scaleType = ImageView.ScaleType.CENTER_CROP
        artwork.setPadding(0, 0, 0, 0)
        artwork.background = null
    }

    private fun showPlaceholder() {
        val padding = (16 * root.resources.displayMetrics.density).toInt()
        artwork.setImageResource(R.drawable.ic_music_note)
        artwork.imageTintList = ColorStateList.valueOf(root.context.getColor(R.color.on_primary_container))
        artwork.scaleType = ImageView.ScaleType.FIT_CENTER
        artwork.setPadding(padding, padding, padding, padding)
        artwork.setBackgroundColor(root.context.getColor(R.color.primary_container))
    }
}
