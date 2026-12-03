package com.ferhatozcelik.jetpackcomposetemplate.repeat

/**
 * A selection that remembers the order items were picked in, so "play these, in this
 * order" needs no separate sorting step.
 */
class OrderedSelection<K> {

    private val keys = LinkedHashSet<K>()

    val size: Int get() = keys.size
    val isActive: Boolean get() = keys.isNotEmpty()
    val items: List<K> get() = keys.toList()

    /** Adds [key] at the end, or removes it. Returns whether it is selected now. */
    fun toggle(key: K): Boolean = if (keys.remove(key)) false else keys.add(key)

    /** 1 for the first picked, 2 for the second…, 0 if not selected. */
    fun orderOf(key: K): Int = keys.indexOf(key) + 1

    /**
     * Replaces the selection with everything from the first picked item to the last picked
     * one, in the order of [list]. If the last one is above the first, the range runs
     * backwards, so a range can also be played in reverse. Needs two picked items.
     */
    fun selectRange(list: List<K>): Boolean {
        if (keys.size < 2) return false
        val from = list.indexOf(keys.first())
        val to = list.indexOf(keys.last())
        if (from < 0 || to < 0) return false
        val range = if (from <= to) list.subList(from, to + 1) else list.subList(to, from + 1).asReversed()
        keys.clear()
        keys.addAll(range)
        return true
    }

    /** Drops items that are gone, such as songs removed from the library. */
    fun retainAll(present: Collection<K>) {
        keys.retainAll(present.toSet())
    }

    fun clear() = keys.clear()
}
