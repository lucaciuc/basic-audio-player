package com.ferhatozcelik.jetpackcomposetemplate.repeat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrderedSelectionTest {

    private val list = listOf("a", "b", "c", "d", "e")
    private val selection = OrderedSelection<String>()

    @Test
    fun keepsPickOrder() {
        selection.toggle("d")
        selection.toggle("a")
        selection.toggle("c")
        assertEquals(listOf("d", "a", "c"), selection.items)
        assertEquals(1, selection.orderOf("d"))
        assertEquals(3, selection.orderOf("c"))
        assertEquals(0, selection.orderOf("b"))
        assertFalse(selection.toggle("a")) // Unpicking renumbers the rest
        assertEquals(listOf("d", "c"), selection.items)
        assertEquals(2, selection.orderOf("c"))
    }

    @Test
    fun rangeForwards() {
        selection.toggle("b")
        selection.toggle("d")
        assertTrue(selection.selectRange(list))
        assertEquals(listOf("b", "c", "d"), selection.items)
    }

    @Test
    fun rangeBackwards() {
        selection.toggle("e")
        selection.toggle("c")
        assertTrue(selection.selectRange(list))
        assertEquals(listOf("e", "d", "c"), selection.items)
    }

    @Test
    fun rangeUsesFirstAndLastPicked() {
        selection.toggle("a")
        selection.toggle("e")
        selection.toggle("c")
        selection.selectRange(list)
        assertEquals(listOf("a", "b", "c"), selection.items)
    }

    @Test
    fun rangeNeedsTwo() {
        selection.toggle("c")
        assertFalse(selection.selectRange(list))
        assertEquals(listOf("c"), selection.items)
    }

    @Test
    fun retainDropsMissing() {
        selection.toggle("a")
        selection.toggle("x")
        selection.retainAll(list)
        assertEquals(listOf("a"), selection.items)
    }
}
