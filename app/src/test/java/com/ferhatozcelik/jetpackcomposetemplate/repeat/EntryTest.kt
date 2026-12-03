package com.ferhatozcelik.jetpackcomposetemplate.repeat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EntryTest {

    private fun entry(times: Int, part: Part? = null) = Entry.of("content://x", "Song", null, part, times)

    @Test
    fun wholeSongPartIsStoredAsNone() {
        assertNull(entry(1, Part(0, null)).part)
        assertEquals(Part(0, 5_000), entry(1, Part(0, 5_000)).part)
    }

    @Test(expected = IllegalArgumentException::class)
    fun endMustFollowStart() {
        Part(5_000, 5_000)
    }

    @Test(expected = IllegalArgumentException::class)
    fun timesAreBounded() {
        entry(0)
    }

    @Test
    fun repeatsBecomeQueueItemsInARow() {
        val entries = listOf(entry(1), entry(3), entry(2))
        assertEquals(listOf(0, 1, 1, 1, 2, 2), QueuePlan.expand(entries))
        assertEquals(0, QueuePlan.firstItemOf(entries, 0))
        assertEquals(1, QueuePlan.firstItemOf(entries, 1))
        assertEquals(4, QueuePlan.firstItemOf(entries, 2))
    }
}
