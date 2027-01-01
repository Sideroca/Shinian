package com.sideroca.shinian.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UiControlRegistryBuilderTest {
    private fun d(id: String) = UiControlDescriptor(controlId = id, page = "look")

    @Test
    fun explicitOverrideBeatsBatchAndUnknownOverrideKept() {
        val descriptors = listOf(d("look.a"), d("look.b"))
        val explicit = UiControlOverride(
            controlId = "look.a",
            visual = UiVisualSpec(fillColor = 0xFF112233.toInt())
        )
        val batch = listOf(
            UiBatchRule(id = "b1", targets = "look.*", image = "x.png", fillColor = 0xFF445566.toInt())
        )
        val bad = UiControlOverride(controlId = "other.x")
        val reg = UiControlRegistryBuilder.build(
            descriptors,
            mapOf("look.a" to explicit, "other.x" to bad),
            batch,
            "look"
        )
        assertEquals(0xFF112233.toInt(), reg.overrides["look.a"]!!.visual.fillColor)
        assertEquals("x.png", reg.overrides["look.b"]!!.visual.normalImage)
        // 未登记控件覆盖不能丢：弹窗/动态发现控件在登记前也要能命中覆盖
        assertTrue(reg.overrides.containsKey("other.x"))
    }

    @Test
    fun mergeDescriptorsDeduplicatesByControlId() {
        val base = listOf(d("a"), d("b"))
        val discovered = listOf(d("b"), d("c"), d(""))
        val merged = UiControlRegistryBuilder.mergeDescriptors(base, discovered)
        assertEquals(listOf("a", "b", "c"), merged.map { it.controlId })
    }

    @Test
    fun batchRuleWithNoImageOrFillIsIgnored() {
        val reg = UiControlRegistryBuilder.build(
            listOf(d("look.a")), emptyMap(),
            listOf(UiBatchRule(id = "empty", targets = "*", image = "", fillColor = null)),
            "look"
        )
        assertEquals(0, reg.overrides.size)
    }
}
