package com.ferhatozcelik.jetpackcomposetemplate.repeat

import java.math.BigDecimal
import java.math.RoundingMode

/** Reads and writes part boundaries as text: 1:02.5, 62.5, 1:01:02.250. */
object PartTime {

    /** Milliseconds, or null if [text] isn't a time. Accepts "." or "," before the fraction. */
    fun parse(text: String): Long? {
        val fields = text.trim().replace(',', '.').split(':')
        if (fields.size > 3 || fields.any { it.isEmpty() }) return null
        val seconds = fields.last().toBigDecimalOrNull()?.takeIf { it.signum() >= 0 } ?: return null
        val units = fields.dropLast(1).map { field -> field.toLongOrNull()?.takeIf { it >= 0 } ?: return null }
        // With minutes in front, seconds stay under 60; with hours, minutes too.
        if (units.isNotEmpty() && seconds >= BigDecimal(60)) return null
        if (units.size == 2 && units[1] >= 60) return null
        val minutes = units.fold(0L) { acc, v -> acc * 60 + v }
        return minutes * 60_000 + seconds.movePointRight(3).setScale(0, RoundingMode.HALF_UP).toLong()
    }

    /** "1:02.5", "0:07", "1:01:02.25": trailing zeros of the fraction are dropped. */
    fun format(ms: Long): String {
        val total = ms.coerceAtLeast(0)
        val h = total / 3_600_000
        val m = total / 60_000 % 60
        val s = total / 1000 % 60
        val frac = total % 1000
        val fraction = if (frac == 0L) "" else "." + frac.toString().padStart(3, '0').trimEnd('0')
        val ss = s.toString().padStart(2, '0')
        return if (h > 0) "$h:${m.toString().padStart(2, '0')}:$ss$fraction" else "$m:$ss$fraction"
    }

    /** "1:02.5 – 1:30", or "1:02.5 – end". */
    fun label(part: Part, endOfSong: String): String =
        "${format(part.startMs)} – ${part.endMs?.let(::format) ?: endOfSong}"
}
