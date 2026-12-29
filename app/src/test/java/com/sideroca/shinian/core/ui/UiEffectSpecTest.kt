package com.sideroca.shinian.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiEffectSpecTest {
    @Test
    fun parseEffectFieldsRoundTrip() {
        val raw = """{"alpha":0.8,"elevationDp":4,"textColor":"#FF112233","textShadowColor":"#AA000000","textShadowRadiusDp":6,"textShadowDx":1.5,"textShadowDy":2,"glowColor":"#FFFFCC00","glowRadiusDp":8}"""
        val spec = UiEffectSpec.parse(raw)!!
        assertEquals(0.8f, spec.alpha, 0.001f)
        assertEquals(4f, spec.elevationDp!!, 0.001f)
        assertEquals(0xFF112233.toInt(), spec.textColor)
        assertEquals(6f, spec.textShadowRadiusDp!!, 0.001f)
        assertEquals(8f, spec.glowRadiusDp!!, 0.001f)
        assertTrue(spec.hasTextShadow)
        val copy = UiEffectSpec.parse(spec.toJson().toString())!!
        assertEquals(spec.textColor, copy.textColor)
        assertEquals(spec.textShadowColor, copy.textShadowColor)
        assertEquals(spec.glowColor, copy.glowColor)
    }

    @Test
    fun badOrEmptyEffectIsNull() {
        assertNull(UiEffectSpec.parse(""))
        assertNull(UiEffectSpec.parse("{not json"))
        assertNull(UiEffectSpec.parse(null))
    }
}
