package com.ferhatozcelik.jetpackcomposetemplate.library.tags

import com.ferhatozcelik.jetpackcomposetemplate.playback.ByteSource

/**
 * Reads a file's own tags (title, artist, album, …) and stream details (format, rate, bit
 * depth, length) from its first and last bytes, without decoding any audio. Formats: MP3,
 * AAC, M4A, FLAC, Ogg (Vorbis, Opus, Speex, FLAC), WAV and tracker modules. Blocking.
 */
object TagReader {

    /** Null when the format isn't recognised or the file carries nothing. Throws on unreadable files. */
    fun read(source: ByteSource, size: Long, fileName: String): FileInfo? {
        val head = source.read(0, 64)
        if (head.size < 4) return null
        val extension = fileName.substringAfterLast('.', "").lowercase()
        val riff = head.hasAt(0, "RIFF") || head.hasAt(0, "RF64") || head.hasAt(0, "BW64")
        return when {
            extension in Modules.EXTENSIONS -> Modules.read(head, extension)
            head.hasAt(0, "fLaC") -> Flac.read(source, size, 0, TagValues())
            head.hasAt(0, "OggS") -> Ogg.read(source, size)
            riff && head.hasAt(8, "WAVE") -> Wav.read(source, size)
            head.hasAt(4, "ftyp") -> Mp4.read(source, size)
            else -> Mpeg.read(source, size)
        }
    }
}
