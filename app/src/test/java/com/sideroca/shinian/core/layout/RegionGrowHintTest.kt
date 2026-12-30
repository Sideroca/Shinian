package com.sideroca.shinian.core.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RegionGrowHintTest {
    @Test
    fun onlyFullWidthNonCaretRegionsCountAsHorizontal() {
        assertTrue(RegionGrowHint.isHorizontalRegion(TextRegion(0f, 300f, 10f, 100f), 300f))
        assertFalse(RegionGrowHint.isHorizontalRegion(TextRegion(0f, 140f, 10f, 100f), 300f))
        assertFalse(RegionGrowHint.isHorizontalRegion(TextRegion(0f, 300f, 10f, 100f, caretOnly = true), 300f))
    }

    @Test
    fun frameHeightIsClampedForInfiniteRegions() {
        val style = RegionGrowStyle(maxHeightDp = 100f)
        val r = TextRegion(0f, 300f, 20f, Float.MAX_VALUE)
        val frame = RegionGrowHint.frameRect(r, 300f, 1f, style)
        assertEquals(20f, frame.top, 0.01f)
        assertEquals(120f, frame.bottom, 0.01f)
        assertEquals(300f, frame.width, 0.01f)
        val small = TextRegion(0f, 300f, 20f, 60f)
        val f2 = RegionGrowHint.frameRect(small, 300f, 1f, style)
        assertEquals(60f, f2.bottom, 0.01f)
    }

    @Test
    fun twoPathsGrowFromTopLeftAndMeetAtBottomRight() {
        val rect = HintRect(0f, 0f, 100f, 50f)
        val (a, b) = RegionGrowHint.paths(rect)
        assertEquals(150f, a.totalLength, 0.01f)
        assertEquals(150f, b.totalLength, 0.01f)
        val a0 = a.pointAt(0f)!!
        val b0 = b.pointAt(0f)!!
        assertEquals(0f, a0.x, 0.01f); assertEquals(0f, a0.y, 0.01f)
        assertEquals(0f, b0.x, 0.01f); assertEquals(0f, b0.y, 0.01f)
        val aMid = a.pointAt(0.5f)!!
        val bMid = b.pointAt(0.5f)!!
        // A 走过上边 75；B 走完左边 50 再走底边 25
        assertEquals(75f, aMid.x, 0.01f); assertEquals(0f, aMid.y, 0.01f)
        assertEquals(25f, bMid.x, 0.01f); assertEquals(50f, bMid.y, 0.01f)
        val aEnd = a.pointAt(1f)!!
        val bEnd = b.pointAt(1f)!!
        assertEquals(100f, aEnd.x, 0.01f); assertEquals(50f, aEnd.y, 0.01f)
        assertEquals(100f, bEnd.x, 0.01f); assertEquals(50f, bEnd.y, 0.01f)
    }
}
