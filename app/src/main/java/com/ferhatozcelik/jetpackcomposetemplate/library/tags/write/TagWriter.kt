package com.ferhatozcelik.jetpackcomposetemplate.library.tags.write

import com.ferhatozcelik.jetpackcomposetemplate.library.tags.FileInfo
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.Genres
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.Id3
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.TagReader
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.hasAt
import java.util.zip.CRC32

/**
 * Writes tag changes into a file, then reads the file back: the tags must say what was
 * written and the audio must be byte for byte what it was. Otherwise, or on any error, the
 * original is put back from [backup] (a copy of the file made before writing).
 * MP3, FLAC, M4A, Ogg (Vorbis, Opus, Speex, FLAC) and WAV.
 */
object TagWriter {

    enum class Result { WRITTEN, UNSUPPORTED, NO_ACCESS, FAILED }

    /** By extension; the file's first bytes decide how it is written. Tracker modules have no tags to write. */
    fun supports(fileName: String): Boolean =
        fileName.substringAfterLast('.', "").lowercase() in
            setOf("mp3", "flac", "m4a", "m4b", "mp4", "ogg", "oga", "opus", "spx", "wav")

    fun write(file: FileIO, backup: FileIO, fileName: String, requested: TagChanges): Result {
        val changes = requested.trimmed()
        if (changes.isEmpty) return Result.WRITTEN
        val size = file.size()
        val source = file.asSource()
        val flac = source.read(0, 4).hasAt(0, "fLaC") || source.read(Id3.size(source, 0), 4).hasAt(0, "fLaC")
        val extension = fileName.substringAfterLast('.', "").lowercase()
        val head = source.read(0, 12)
        val riff = head.hasAt(0, "RIFF") || head.hasAt(0, "RF64") || head.hasAt(0, "BW64")
        val plan = when {
            flac -> FlacWriter.plan(source, size, changes)
            head.hasAt(0, "OggS") -> OggWriter.plan(source, size, changes)
            riff && head.hasAt(8, "WAVE") -> WavWriter.plan(source, size, changes)
            head.hasAt(4, "ftyp") -> Mp4Writer.plan(source, size, changes)
            extension == "mp3" -> Id3Writer.plan(source, size, changes)
            else -> null
        } ?: return Result.UNSUPPORTED
        return try {
            apply(plan, file, backup)
            if (verify(plan, file, backup, fileName, changes)) {
                Result.WRITTEN
            } else {
                restore(file, backup)
                Result.FAILED
            }
        } catch (e: Exception) {
            runCatching { restore(file, backup) }
            Result.FAILED
        }
    }

    private fun apply(plan: Plan, file: FileIO, backup: FileIO) {
        var at = 0L
        for (piece in plan.pieces) {
            when (piece) {
                is Piece.Data -> file.write(at, piece.bytes)
                is Piece.Copy -> if (piece.from != at) copy(backup, piece.from, file, at, piece.length)
            }
            at += piece.length
        }
        if (file.size() != at) file.truncate(at)
    }

    private fun verify(plan: Plan, file: FileIO, backup: FileIO, fileName: String, changes: TagChanges): Boolean {
        val audioSame = plan.audioCheck?.invoke(file, backup)
            ?: (crc(backup, plan.oldAudioStart, plan.audioLength) == crc(file, plan.newAudioStart, plan.audioLength))
        if (!audioSame) return false
        val info = TagReader.read(file.asSource(), file.size(), fileName) ?: FileInfo()
        fun sameText(expected: String?, actual: String?) = expected == null || expected.ifEmpty { null } == actual
        fun sameNumber(expected: Int?, actual: Int) = expected == null || expected == actual
        return sameText(changes.title, info.title) &&
            sameText(changes.artist, info.artist) &&
            sameText(changes.album, info.album) &&
            sameText(changes.albumArtist, info.albumArtist) &&
            sameText(changes.genre?.let { Genres.name(it) ?: "" }, info.genre) &&
            sameNumber(changes.year, info.year) &&
            sameNumber(changes.track, info.track) &&
            sameNumber(changes.disc, info.disc)
    }

    private fun restore(file: FileIO, backup: FileIO) {
        val size = backup.size()
        copy(backup, 0, file, 0, size)
        if (file.size() != size) file.truncate(size)
    }

    private fun copy(from: FileIO, fromOffset: Long, to: FileIO, toOffset: Long, length: Long) {
        var done = 0L
        while (done < length) {
            val chunk = from.read(fromOffset + done, minOf(CHUNK.toLong(), length - done).toInt())
            if (chunk.isEmpty()) throw IllegalStateException("backup ended early")
            to.write(toOffset + done, chunk)
            done += chunk.size
        }
    }

    private fun crc(file: FileIO, offset: Long, length: Long): Long {
        val crc = CRC32()
        var done = 0L
        while (done < length) {
            val chunk = file.read(offset + done, minOf(CHUNK.toLong(), length - done).toInt())
            if (chunk.isEmpty()) break
            crc.update(chunk)
            done += chunk.size
        }
        return if (done == length) crc.value else -1
    }

    private const val CHUNK = 1 shl 20
}
