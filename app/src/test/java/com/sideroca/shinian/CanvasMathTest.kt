package com.sideroca.shinian

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CanvasMathTest {

    @Test
    fun hugeTranslationIsClampedAndContentStaysVisible() {
        val viewW = 1440f
        val viewH = 2400f
        val scale = 0.6f
        val content = CanvasMath.Bounds(100f, 100f, 1000f, 800f)
        val st = CanvasMath.clamp(
            CanvasMath.State(scale, 73_392_088f, -31_437_315f),
            viewW, viewH,
            viewW * 2f * scale, viewH * 2f * scale,
            56f, 0.1f, 4f, content
        )
        assertTrue(st.tx.isFinite())
        assertTrue(st.ty.isFinite())
        assertTrue(st.tx in -2000f..2000f)
        assertTrue(st.ty in -3000f..2500f)
        val left = content.left * st.scale + st.tx
        val right = content.right * st.scale + st.tx
        assertTrue("content should intersect viewport", right >= 56f && left <= viewW - 56f)
    }

    @Test
    fun nanAndInfinityAreSanitized() {
        val st = CanvasMath.sanitize(
            CanvasMath.State(Float.NaN, Float.NaN, Float.POSITIVE_INFINITY),
            0.1f, 4f
        )
        assertEquals(1f, st.scale, 0.0001f)
        assertEquals(0f, st.tx, 0.0001f)
        assertEquals(0f, st.ty, 0.0001f)
    }

    @Test
    fun zoomAtKeepsFocusPoint() {
        val st = CanvasMath.zoomAt(
            CanvasMath.State(1f, 0f, 0f),
            700f, 400f,
            0f, 0f,
            2f,
            0.1f, 4f,
            null, 0f
        )
        assertEquals(2f, st.scale, 0.0001f)
        assertEquals(-700f, st.tx, 0.01f)
        assertEquals(-400f, st.ty, 0.01f)
    }

    @Test
    fun zoomFocusIsClampedToContentBounds() {
        val st = CanvasMath.zoomAt(
            CanvasMath.State(1f, 0f, 0f),
            1400f, 400f,
            0f, 0f,
            2f,
            0.1f, 4f,
            CanvasMath.Bounds(100f, 100f, 500f, 500f),
            48f
        )
        // 焦点被夹到 500+48=548；tx = 548 - 2*548
        assertEquals(-548f, st.tx, 0.01f)
    }

    @Test
    fun screenToCanvasRoundTrip() {
        val s = CanvasMath.State(0.6f, 40f, 431f)
        val (cx, cy) = CanvasMath.screenToCanvas(s, 400f, 800f, 0f, 500f)
        assertEquals((400f - 40f) / 0.6f, cx, 0.01f)
        assertEquals((800f - 500f - 431f) / 0.6f, cy, 0.01f)
    }
}
