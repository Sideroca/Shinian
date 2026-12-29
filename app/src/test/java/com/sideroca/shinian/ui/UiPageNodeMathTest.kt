package com.sideroca.shinian.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiPageNodeMathTest {
    @Test
    fun sliderRulesClampAndFormat() {
        assertEquals(100, UiPageNodeMath.sliderRange(0, 100))
        assertEquals(1, UiPageNodeMath.sliderRange(10, 10))
        assertEquals(0, UiPageNodeMath.sliderProgress(-5, 0, 100))
        assertEquals(100, UiPageNodeMath.sliderProgress(200, 0, 100))
        assertEquals(35, UiPageNodeMath.sliderProgress(45, 10, 100))
        assertEquals(10, UiPageNodeMath.sliderValueAt(0, 10, 100))
        assertEquals(100, UiPageNodeMath.sliderValueAt(999, 10, 100))
        assertEquals("音量：42%", UiPageNodeMath.sliderLabel("音量", 42, "%"))
    }

    @Test
    fun conditionRepeatAndActionRules() {
        assertTrue(UiPageNodeMath.conditionVisible(true, true))
        assertFalse(UiPageNodeMath.conditionVisible(true, false))
        assertTrue(UiPageNodeMath.conditionVisible(null, false))
        assertFalse(UiPageNodeMath.conditionVisible(null, true))

        assertEquals(3, UiPageNodeMath.repeatCount(3, 9))
        assertEquals(5, UiPageNodeMath.repeatCount(null, 5))
        assertEquals(1, UiPageNodeMath.repeatCount(0, 0))

        assertEquals("状态文案", UiPageNodeMath.actionLabel("默认", "act.id", "状态文案"))
        assertEquals("默认", UiPageNodeMath.actionLabel("默认", "act.id", "  "))
        assertEquals("act.id", UiPageNodeMath.actionLabel("  ", "act.id", null))
        assertTrue(UiPageNodeMath.actionEnabled(true, null))
        assertFalse(UiPageNodeMath.actionEnabled(true, false))
        assertFalse(UiPageNodeMath.actionEnabled(false, true))
        assertEquals(1f, UiPageNodeMath.actionAlpha(true), 1e-6f)
        assertEquals(0.4f, UiPageNodeMath.actionAlpha(false), 1e-6f)
    }
}
