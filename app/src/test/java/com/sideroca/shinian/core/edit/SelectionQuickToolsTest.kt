package com.sideroca.shinian.core.edit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 长按选区第一面板常用三按钮：默认/偏好/使用频次解析与持久化编码。 */
class SelectionQuickToolsTest {
    @Test
    fun defaultIsThreeSensibleToolsWithoutFixedSearch() {
        val ids = SelectionQuickTools.resolve(emptyMap(), emptyList())
        assertEquals(listOf("char_spacing", "char_font", "cleanup"), ids)
        assertFalse(ids.contains("search"))
        assertEquals(3, ids.size)
    }

    @Test
    fun preferredOrderWinsAndInvalidOrDuplicatedAreFiltered() {
        val ids = SelectionQuickTools.resolve(
            usage = mapOf("bold" to 99),
            preferred = listOf("color", "not_a_tool", "color", "italic", "quote", "bold"),
            availableIds = SelectionQuickTools.eligibleSet()
        )
        assertEquals(listOf("color", "italic", "quote"), ids)
    }

    @Test
    fun usageFrequencyFillsRemainingSlotsAndTiesUseStableOrder() {
        val ids = SelectionQuickTools.resolve(
            usage = mapOf("bold" to 7, "shadow" to 3, "italic" to 3),
            preferred = listOf("font_size"),
            availableIds = SelectionQuickTools.eligibleSet()
        )
        assertEquals(listOf("font_size", "bold", "italic"), ids)
    }

    @Test
    fun unavailableToolsAreNeverReturned() {
        val available = setOf("bold", "color", "quote")
        val ids = SelectionQuickTools.resolve(
            usage = mapOf("char_spacing" to 100),
            preferred = listOf("char_spacing", "image"),
            availableIds = available
        )
        assertEquals(listOf("bold", "color", "quote"), ids)
        assertTrue(ids.all { it in available })
    }

    @Test
    fun usageAndPreferredEncodingRoundTrip() {
        val usage = mapOf("bold" to 3, "color" to 12, "bad" to 0)
        val encoded = SelectionQuickTools.encodeUsage(usage)
        assertEquals(mapOf("bold" to 3, "color" to 12), SelectionQuickTools.parseUsage(encoded))
        assertEquals(emptyMap<String, Int>(), SelectionQuickTools.parseUsage("broken,id:,x:-2"))
        val pref = listOf("quote", "bold", "quote", "cleanup")
        assertEquals(listOf("quote", "bold", "cleanup"), SelectionQuickTools.parsePreferred(SelectionQuickTools.encodePreferred(pref)))
        assertTrue(SelectionQuickTools.parsePreferred(null).isEmpty())
    }
}
