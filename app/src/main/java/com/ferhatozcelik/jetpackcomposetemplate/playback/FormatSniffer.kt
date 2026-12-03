package com.ferhatozcelik.jetpackcomposetemplate.playback

/** The native decoders. The ids must match jni_bridge.cpp. */
enum class DecoderKind(val id: Int, val library: String) {
    /** XM, MOD, S3M, IT and MPTM tracker modules, rendered by libopenmpt. */
    MODULE(1, "libopenmpt"),

    /** FLAC, decoded by libFLAC. */
    FLAC(2, "libFLAC"),

    /** Speex in Ogg (.spx, or .ogg files that carry Speex), decoded by libspeex. */
    SPEEX(3, "libspeex"),
}

/** Reads part of a file. Returns fewer bytes than asked for near the end of the file. */
fun interface ByteSource {
    fun read(offset: Long, length: Int): ByteArray
}

/**
 * Decides, from the first bytes of a file and its name, whether it needs one of the native
 * decoders. Everything else (MP3, AAC, M4A, Opus, Vorbis, WAV) is left to ExoPlayer and
 * Android's decoders, which can hand MP3 and AAC to the audio chip.
 *
 * FLAC always goes to libFLAC: Samsung's FLAC decoder garbles 24-bit files when asked for
 * float output (they play too fast and distorted), and FLAC is never offloaded anyway.
 */
object FormatSniffer {

    private val MODULE_EXTENSIONS = setOf("xm", "mod", "s3m", "it", "mptm")

    fun detect(source: ByteSource, fileName: String?): DecoderKind? {
        val extension = fileName?.substringAfterLast('.', "")?.lowercase()
        if (extension in MODULE_EXTENSIONS) return DecoderKind.MODULE

        val head = source.read(0, 64)
        return when {
            head.startsWith("fLaC") -> flacKind(head, 0)
            head.startsWith("ID3") -> {
                // FLAC with an ID3 tag in front (not standard, but common): look past the tag.
                val tagEnd = id3Size(head) ?: return null
                val flac = source.read(tagEnd, 64)
                if (flac.startsWith("fLaC")) flacKind(flac, 0) else null
            }
            head.startsWith("OggS") -> if (isOggSpeex(head)) DecoderKind.SPEEX else null
            head.startsWith("Extended Module: ") -> DecoderKind.MODULE
            head.startsWith("IMPM") -> DecoderKind.MODULE
            head.hasAt(44, "SCRM") -> DecoderKind.MODULE
            else -> null
        }
    }

    /** Reads the STREAMINFO block that follows the "fLaC" marker. */
    private fun flacKind(b: ByteArray, at: Int): DecoderKind? {
        if (b.size < at + 26) return null
        val o = at + 8 // Marker, then the 4-byte block header.
        val totalSamples = ((b.u(o + 13) and 0x0F).toLong() shl 32) or
            (b.u(o + 14).toLong() shl 24) or (b.u(o + 15).toLong() shl 16) or
            (b.u(o + 16).toLong() shl 8) or b.u(o + 17).toLong()
        // The app's decoder needs the length up front to describe the stream. Files without it
        // are rare and are left to Android (its stock FLAC decoder, see buildPlayer).
        return if (totalSamples > 0) DecoderKind.FLAC else null
    }

    /** The first packet of an Ogg Speex stream starts with "Speex" and three spaces. */
    private fun isOggSpeex(b: ByteArray): Boolean {
        if (b.size < 27) return false
        val packetStart = 27 + b.u(26) // Page header, then one byte per segment.
        return b.hasAt(packetStart, "Speex   ")
    }

    /** Total size of an ID3v2 tag, from its header. */
    private fun id3Size(b: ByteArray): Long? {
        if (b.size < 10) return null
        var size = 0L
        for (i in 6..9) size = (size shl 7) or (b.u(i) and 0x7F).toLong()
        val footer = if (b.u(5) and 0x10 != 0) 10 else 0
        return 10 + size + footer
    }

    private fun ByteArray.u(i: Int) = this[i].toInt() and 0xFF

    private fun ByteArray.startsWith(text: String) = hasAt(0, text)

    private fun ByteArray.hasAt(offset: Int, text: String): Boolean {
        if (size < offset + text.length) return false
        for (i in text.indices) if (this[offset + i] != text[i].code.toByte()) return false
        return true
    }
}
