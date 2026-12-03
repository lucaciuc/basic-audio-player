package com.ferhatozcelik.jetpackcomposetemplate.volume

/**
 * Whether "Disable absolute volume" is on in Developer options. With it on, Bluetooth
 * headphones keep a volume of their own besides Android's, and the phone can't see or set
 * it. Android has no app API for the switch, so this reads the system property behind it
 * with Android's getprop tool. Android may hide that property from apps, and it doesn't
 * exist until the switch is first used, so "not visible" is a possible answer.
 * Blocking: runs a small process.
 */
object AbsoluteVolume {

    const val PROPERTY = "persist.bluetooth.disableabsvol"

    enum class State { DISABLED, NOT_DISABLED, NOT_VISIBLE }

    /** [related]: the volume-related Bluetooth properties apps can see, for the info screen. */
    class Report(val state: State, val related: Map<String, String>)

    fun read(): Report {
        val properties = runCatching { properties() }.getOrDefault(emptyMap())
        return report(properties)
    }

    internal fun report(properties: Map<String, String>): Report {
        val value = properties[PROPERTY]
        val state = when (value?.lowercase()) {
            null -> State.NOT_VISIBLE
            "true", "1" -> State.DISABLED
            else -> State.NOT_DISABLED
        }
        val related = properties.filterKeys { key ->
            "absvol" in key || "abs_vol" in key || ("bluetooth" in key && "vol" in key)
        }
        return Report(state, related.toSortedMap())
    }

    /** Lines of getprop's output: "[name]: [value]". */
    internal fun parse(text: String): Map<String, String> =
        LINE.findAll(text).associate { it.groupValues[1] to it.groupValues[2] }

    private fun properties(): Map<String, String> {
        val process = ProcessBuilder("/system/bin/getprop").redirectErrorStream(true).start()
        try {
            return parse(process.inputStream.bufferedReader().use { it.readText() })
        } finally {
            process.destroy()
        }
    }

    private val LINE = Regex("""^\[([^\]]+)]: \[(.*)]$""", RegexOption.MULTILINE)
}
