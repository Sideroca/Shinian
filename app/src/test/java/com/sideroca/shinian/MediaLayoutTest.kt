package com.sideroca.shinian

import android.text.SpannableStringBuilder
import android.text.Spanned
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MediaLayoutTest {

    private class FakeMeasurer : FlowLayout.FlowMeasurer {
        override fun measure(text: Spanned, from: Int, to: Int): FlowLayout.Measured =
            FlowLayout.Measured(width = 10f * (to - from), ascent = -10f, descent = 4f)
        override fun measureReplacement(text: Spanned, span: android.text.style.ReplacementSpan, start: Int, end: Int): FlowLayout.Measured =
            FlowLayout.Measured(20f, -10f, 4f, span)
        override fun base(): FlowLayout.Measured = FlowLayout.Measured(0f, -10f, 4f)
    }

    private class FakeMedia(
        var w: Float, var h: Float,
        hasPos: Boolean = false, x: Float = 0f, y: Float = 0f,
        var shapeName: String = MediaShape.RECT, var radius: Float = 0f
    ) : FlowElementSpan {
        var has = hasPos
        var px = x
        var py = y
        override fun flowKind(): String = "image"
        override fun flowMode(): String = Doc.FloatMode.LEFT
        override fun flowWidthPx(): Float = w
        override fun flowHeightPx(): Float = h
        override fun flowSetWidthPx(pxWidth: Float) {
            val ratio = h / w.coerceAtLeast(1f)
            w = pxWidth.coerceAtLeast(1f)
            h = w * ratio
        }
        override fun flowHasExplicitPlacement(): Boolean = has
        override fun flowX(): Float = px
        override fun flowY(): Float = py
        override fun flowSetPlacement(x: Float, y: Float) { has = true; px = x; py = y }
        override fun flowShape(): String = shapeName
        override fun flowShapeRadius(): Float = radius
        override fun flowSetShape(shape: String, radius: Float) { shapeName = shape; this.radius = radius }
    }

    private fun cfg(width: Float = 300f) =
        FlowLayout.Config(contentWidth = width, baseFontPx = 10f, mediaGapPx = 10f)

    @Test
    fun explicitMediaStaysFixedWhenNewlinesInsertedBeforeIt() {
        val m = FakeMedia(100f, 80f, true, 0f, 30f)
        val sb = SpannableStringBuilder("a\n\uFFFC")
        sb.setSpan(m, 2, 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val p1 = FlowLayout(FakeMeasurer()).layout(sb, cfg()).pages.single()
        assertEquals(30f, p1.placements.single().y, 0.01f)
        // 在媒体前再加很多回车：媒体位置仍不变（不被文字流推走）
        val sb2 = SpannableStringBuilder("\n\n\n" + sb.toString())
        val m2 = FakeMedia(100f, 80f, true, 0f, 30f)
        sb2.setSpan(m2, 5, 6, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val p2 = FlowLayout(FakeMeasurer()).layout(sb2, cfg()).pages.single()
        assertEquals(30f, p2.placements.single().y, 0.01f)
    }

    @Test
    fun explicitMediaCreatesLeftRightTextRegions() {
        val m = FakeMedia(100f, 80f, true, 100f, 0f)
        val sb = SpannableStringBuilder("\uFFFC" + "a".repeat(60))
        sb.setSpan(m, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val page = FlowLayout(FakeMeasurer()).layout(sb, cfg()).pages.single()
        val pl = page.placements.single()
        assertEquals(100f, pl.x, 0.01f)
        val row = page.rows.first { it.y == 0f }
        assertTrue("媒体左侧应有文字区间", row.intervals.any { it.x0 <= 1f && it.x1 <= 90.5f })
        assertTrue("媒体右侧应有文字区间", row.intervals.any { it.x0 >= 210f && it.x1 >= 299f })
        for (g in row.glyphs) {
            assertFalse("glyph 不能压到媒体矩形", g.x < pl.x + pl.width - 0.5f && g.x + g.width > pl.x + 0.5f)
        }
    }

    @Test
    fun sameRowMediaKeepTheirOwnPositionsAndDoNotPushDown() {
        val a = FakeMedia(100f, 60f, true, 0f, 0f)
        val b = FakeMedia(100f, 60f, true, 110f, 0f)
        val sb = SpannableStringBuilder("\uFFFC\uFFFC")
        sb.setSpan(a, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(b, 1, 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val page = FlowLayout(FakeMeasurer()).layout(sb, cfg()).pages.single()
        assertEquals(2, page.placements.size)
        assertEquals(0f, page.placements[0].x, 0.01f)
        assertEquals(0f, page.placements[1].y, 0.01f)
        assertEquals(110f, page.placements[1].x, 0.01f)
    }

    @Test
    fun newMediaShrinksIntoRemainingSpaceExistingUnchanged() {
        val a = FakeMedia(100f, 50f, true, 0f, 0f)
        val sb = SpannableStringBuilder("\uFFFC")
        sb.setSpan(a, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val fresh = FakeMedia(100f, 50f)
        MediaLayout.placeNew(sb, fresh, 200f, 0f, 10f)
        assertEquals(100f, a.flowWidthPx(), 0.01f)
        assertTrue(fresh.flowHasExplicitPlacement())
        assertEquals(110f, fresh.flowX(), 0.01f)
        assertEquals(90f, fresh.flowWidthPx(), 0.01f)
        assertEquals(45f, fresh.flowHeightPx(), 0.01f)
    }

    @Test
    fun expandingFirstSqueezesRightNeighborShrinkingDoesNotEnlargeIt() {
        val a = FakeMedia(80f, 40f, true, 0f, 0f)
        val b = FakeMedia(100f, 40f, true, 90f, 0f)
        val sb = SpannableStringBuilder("\uFFFC\uFFFC")
        sb.setSpan(a, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(b, 1, 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        a.flowSetWidthPx(120f)
        MediaLayout.squeezeRightNeighbors(sb, a, 200f, 10f, 40f)
        assertEquals(120f, a.flowWidthPx(), 0.01f)
        assertTrue("右边被挤小", b.flowWidthPx() < 100f)
        assertEquals(70f, b.flowWidthPx(), 0.01f)
        assertEquals(130f, b.flowX(), 0.01f)
        // 第一个缩小：右边的保持不变（不自动放大）
        a.flowSetWidthPx(60f)
        MediaLayout.squeezeRightNeighbors(sb, a, 200f, 10f, 40f)
        assertEquals(70f, b.flowWidthPx(), 0.01f)
        assertEquals(130f, b.flowX(), 0.01f)
    }
}
