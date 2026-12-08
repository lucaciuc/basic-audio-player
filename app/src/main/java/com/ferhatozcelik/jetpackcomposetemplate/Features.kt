package com.ferhatozcelik.jetpackcomposetemplate

/**
 * Switches for the optional features. Turning one off hides its buttons and menus; R8 then
 * drops the code that only they reach. The playback engine underneath (queue entries with
 * parts and repeat counts, see the `repeat` package) always stays, since playing the
 * library uses it too.
 *
 * To remove a feature for good, set it to false, then delete the files named below and
 * the code behind each `if (Features.X)`.
 */
object Features {
    /** Repeat button on the player card: off, whole queue, each song; long-press for a count. */
    const val REPEAT = true

    /** Shuffle button on the player card. */
    const val SHUFFLE = true

    /** A–B button on the player card: loop a part of the playing song. File: repeat/AbLoop.kt. */
    const val AB_LOOP = true

    /**
     * Long-press songs in the library to select them, in the order tapped; play the
     * selection, a range between two songs, or add it to a playlist.
     * File: ui/ListSelection.kt.
     */
    const val SELECTION = true

    /**
     * Saved playlists and the queue editor: reorder, parts of songs, play counts.
     * Files: repeat/Playlists.kt, ui/PlaylistActivity.kt, ui/EntryAdapter.kt,
     * ui/PartDialog.kt, ui/PlaylistDialogs.kt, ui/DragReorder.kt.
     */
    const val PLAYLISTS = true

    /**
     * Volume sliders on the player card: Android's media volume, and the app's own volume
     * per output device, which shows by itself below Android's lowest step.
     * Files: the volume package, ui/VolumeControls.kt.
     */
    const val VOLUME = true

    /**
     * Read tags and stream details from the files themselves, for songs in added folders and
     * songs Android's index has no artist or quality details for. Files: library/tags/,
     * library/TagCache.kt, library/TagScanner.kt.
     */
    const val FILE_TAGS = true

    /** The sort button in the library, and the sorted-by value under each song. File: ui/SortDialog.kt. */
    const val SORTING = true

    /** Song details: tap the player card's title, or select one song and tap ⓘ. File: ui/TrackDetails.kt. */
    const val TRACK_DETAILS = true

    /** A repeat button in the notification and on the lock screen. File: playback/SystemMediaControls.kt (SessionButton). */
    const val NOTIFICATION_REPEAT = true

    /** Searching the library, by any tag or label, with field words like "artist:". Files: library/Search.kt, ui/SearchBar.kt. */
    const val SEARCH = true

    /**
     * Editing songs' tags in the app (kept by the app, shown on top of the file's own).
     * Files: library/SongEdits.kt, ui/EditTagsDialog.kt.
     */
    const val EDIT_TAGS = true

    /** The listener's own labels on songs ("workout"), found by search with #label. Kept in library/SongEdits.kt. */
    const val LABELS = true

    /**
     * "Also write into the file" when editing tags: MP3 and FLAC so far. Files:
     * library/tags/write/, library/FileTagWriter.kt.
     */
    const val WRITE_TAGS = true
}
