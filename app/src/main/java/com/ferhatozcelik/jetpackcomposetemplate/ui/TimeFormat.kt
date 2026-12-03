package com.ferhatozcelik.jetpackcomposetemplate.ui

/** 0:42, 3:07, 1:02:03 */
fun formatTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = total / 60 % 60
    val s = total % 60
    val ss = if (s < 10) "0$s" else "$s"
    return when {
        h > 0 -> "$h:${if (m < 10) "0$m" else "$m"}:$ss"
        else -> "$m:$ss"
    }
}
