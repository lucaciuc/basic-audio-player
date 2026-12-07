package com.ferhatozcelik.jetpackcomposetemplate.library.tags

/**
 * Tracker modules keep a song title in their header (and nothing else a player would show).
 * Their length needs the module played through, which the scanner asks libopenmpt for.
 */
internal object Modules {

    val EXTENSIONS = setOf("xm", "mod", "s3m", "it", "mptm")
    val CODECS = setOf("XM", "MOD", "S3M", "IT", "MPTM")

    /** [head]: the file's first bytes (64 are enough). */
    fun read(head: ByteArray, extension: String): FileInfo {
        val (codec, title) = when {
            head.hasAt(0, "Extended Module: ") -> "XM" to head.fixedText(17, 20)
            head.hasAt(0, "IMPM") -> (if (extension == "mptm") "MPTM" else "IT") to head.fixedText(4, 26)
            head.hasAt(44, "SCRM") -> "S3M" to head.fixedText(0, 28)
            else -> "MOD" to head.fixedText(0, 20)
        }
        return FileInfo(title = title, codec = codec)
    }
}
