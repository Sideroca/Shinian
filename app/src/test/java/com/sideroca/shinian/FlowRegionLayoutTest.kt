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
class FlowRegionLayoutTest {

    private class FakeMeasurer : FlowLayout.FlowMeasurer {
        override fun measure(text: Spanned, from: Int, to: Int): FlowLayout.Measured =
            FlowLayout.Measured(10f * (to - from), -10f, 4f)
        override fun measureReplacement(text: Spanned, span: android.text.style.ReplacementSpan, start: Int, end: Int): FlowLayout.Measured =
            FlowLayout.Measured(20f, -10f, 4f, span)
        override fun base(): FlowLayout.Measured = FlowLayout.Measured(0f, -10f, 4f)
    }

    private fun textWithPlaceholder(n: Int = 1): SpannableStringBuilder {
        val sb = SpannableStringBuilder("\uFFFC".repeat(n))
        return sb
    }

    private fun placement(offset: Int, x: Float, y: Float, w: Float, h: Float): FlowLayout.Placement =
        FlowLayout.Placement(offset, x, y, w, h, Doc.FloatMode.LEFT, "image")

    private fun cfg(width: Float = 300f, extra: Float = 0f) =
        FlowLayout.Config(contentWidth = width, baseFontPx = 10f, mediaGapPx = 10f, textMediaGapPx = 5f, lineSpacingExtra = extra)

    @Test
    fun textAfterPlaceholderFlowsInRightRegionWithIndependentCursor() {
        val m = FlowRegions.Rect(100f, 0f, 200f, 80f)
        val regions = FlowRegions.compute(listOf(m), 300f, 7f, 5f)
        val sb = SpannableStringBuilder("\uFFFC" + "a".repeat(12))
        val pl = placement(0, 100f, 0f, 100f, 80f)
        val res = FlowRegionLayout(sb, cfg(), regions, listOf(pl), FakeMeasurer()).layout()
        assertTrue(res.lines.size >= 2)
        val rightX = regions.first { it.x0 >= 200f }.x0
        for (l in res.lines) {
            assertTrue("媒体后文字应在右区，x0=${l.x0}", l.x0 >= rightX - 0.01f)
        }
        assertTrue("右区换行仍留右区，y 应递增", res.lines[1].y > res.lines[0].y)
    }

    @Test
    fun softBoundaryAllowsNextLineToStartBeforeRegionBottomAndMarkOverflow() {
        val regions = listOf(
            FlowRegions.Region(0f, 20f, 0f, 30f),   // 每行 2 字，高度 30 → 2 整行(28) + 第 3 行顶 28<30 可越界
            FlowRegions.Region(150f, 300f, 0f, 100f)
        )
        val sb = SpannableStringBuilder("a".repeat(14))
        val res = FlowRegionLayout(sb, cfg(), regions, emptyList(), FakeMeasurer()).layout()
        val firstCol = res.lines.filter { it.regionIndex == 0 }
        assertEquals(3, firstCol.size)
        assertFalse(firstCol[0].softOverflow)
        assertFalse(firstCol[1].softOverflow)
        assertTrue("第 3 行应从 28 开始并越过 30 的底边", firstCol[2].y >= 28f - 0.01f && firstCol[2].softOverflow)
        assertTrue("之后的完整行去右区顶部", res.lines.any { it.regionIndex == 1 && it.y <= 0.01f })
    }

    @Test
    fun lowerFullWidthRegionStartsBelowSoftOverflowSpecialBand() {
        val regions = listOf(
            FlowRegions.Region(0f, 20f, 0f, 30f),
            FlowRegions.Region(0f, 300f, 30f, 200f)
        )
        val sb = SpannableStringBuilder("a".repeat(50))
        val res = FlowRegionLayout(sb, cfg(), regions, emptyList(), FakeMeasurer()).layout()
        val firstCol = res.lines.filter { it.regionIndex == 0 }
        val below = res.lines.first { it.regionIndex == 1 }
        val lastSpecialBottom = firstCol.last().bottom
        assertTrue("下方完整整行必须从越界特殊行底部之后开始：${below.y} vs $lastSpecialBottom", below.y >= lastSpecialBottom - 0.01f)
    }

    @Test
    fun newlineStaysInCurrentRegion() {
        val regions = listOf(
            FlowRegions.Region(0f, 100f, 0f, 200f),
            FlowRegions.Region(150f, 300f, 0f, 200f)
        )
        val sb = SpannableStringBuilder("a\nb\nc")
        val res = FlowRegionLayout(sb, cfg(), regions, emptyList(), FakeMeasurer()).layout()
        val col0 = res.lines.filter { it.regionIndex == 0 }
        assertEquals(3, col0.size)
        assertEquals(0, res.lines.count { it.regionIndex == 1 })
    }

    @Test
    fun noMediaRegionStartsAtTopAndFlowsDown() {
        val regions = FlowRegions.compute(emptyList(), 300f, 7f, 5f)
        val sb = SpannableStringBuilder("a".repeat(20))
        val res = FlowRegionLayout(sb, cfg(), regions, emptyList(), FakeMeasurer()).layout()
        assertTrue(res.lines.isNotEmpty())
        assertEquals(0f, res.lines[0].y, 0.01f)
        assertTrue(res.lines[0].glyphs.size >= 20)
    }
}
