package com.ferhatozcelik.jetpackcomposetemplate.volume

import org.junit.Assert.assertEquals
import org.junit.Test

class AbsoluteVolumeTest {

    private val getprop = """
        [persist.bluetooth.a2dp_offload.disabled]: [false]
        [persist.bluetooth.disableabsvol]: [true]
        [ro.product.model]: [SM-S908B]
        [persist.bluetooth.max_volume]: [15]
        [empty.value]: []
    """.trimIndent()

    @Test
    fun parsesGetprop() {
        val properties = AbsoluteVolume.parse(getprop)
        assertEquals("true", properties["persist.bluetooth.disableabsvol"])
        assertEquals("SM-S908B", properties["ro.product.model"])
        assertEquals("", properties["empty.value"])
        assertEquals(5, properties.size)
    }

    @Test
    fun states() {
        assertEquals(AbsoluteVolume.State.DISABLED, AbsoluteVolume.report(AbsoluteVolume.parse(getprop)).state)
        assertEquals(
            AbsoluteVolume.State.NOT_DISABLED,
            AbsoluteVolume.report(mapOf(AbsoluteVolume.PROPERTY to "false")).state,
        )
        assertEquals(AbsoluteVolume.State.NOT_VISIBLE, AbsoluteVolume.report(emptyMap()).state)
    }

    @Test
    fun keepsOnlyVolumeRelatedProperties() {
        val related = AbsoluteVolume.report(AbsoluteVolume.parse(getprop)).related
        assertEquals(listOf("persist.bluetooth.disableabsvol", "persist.bluetooth.max_volume"), related.keys.toList())
    }
}
