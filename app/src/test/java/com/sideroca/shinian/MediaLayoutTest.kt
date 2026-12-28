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
        // 新区域排版：每行只属于自己的列；占位符后的文字直接进入媒体右侧区域
        val rightRows = page.rows.filter { it.glyphs.isNotEmpty() }
        assertTrue("媒体后应有文字行", rightRows.isNotEmpty())
        for (r in rightRows) {
            if (r.y < pl.y + pl.height - 0.5f) {
                assertTrue("媒体右侧行应位于右区: ${r.intervals}", r.intervals.any { it.x0 >= 202f - 0.5f && it.x1 >= 299f })
                for (g in r.glyphs) {
                    assertFalse("glyph 不能压到媒体矩形", g.x < pl.x + pl.width - 0.5f && g.x + g.width > pl.x + 0.5f)
                    assertTrue("glyph 应在媒体右侧 x=${g.x}", g.x >= 200f)
                }
            }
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
    @Test
    fun gapBetweenExplicitMediaCanHostTextColumn() {
        // 两个显式媒体之间留 70px 缝隙；baseFont=50px，安全边各12.5px 后仍有45px可写一列
        val a = FakeMedia(100f, 80f, true, 0f, 0f)
        val b = FakeMedia(100f, 80f, true, 170f, 0f)
        val cfg = FlowLayout.Config(contentWidth = 300f, baseFontPx = 50f, mediaGapPx = 32.5f)
        val regions = FlowRegions.compute(
            listOf(FlowRegions.Rect(0f, 0f, 100f, 80f), FlowRegions.Rect(170f, 0f, 270f, 80f)),
            cfg.contentWidth, (cfg.baseFontPx * 0.7f).coerceAtLeast(1f), cfg.textMediaGapPx
        )
        val gap = FlowRegions.regionsAt(regions, 0f).firstOrNull { it.x0 >= 112f && it.x1 <= 158f }
        assertTrue("两张固定媒体之间应有可写窄列，regions=$regions", gap != null)
    }

    @Test
    fun textBelowShorterRightMediaExpandsToFullRemainingWidth() {
        // 左媒体更高(0..100,高160)，右媒体较矮(170..270,高60)；右媒体下方(60<y<160)的右列
        // 左缘应与右媒体左缘 170 对齐，而不是从 105 一路铺进原缝隙。
        val a = FakeMedia(100f, 160f, true, 0f, 0f)
        val b = FakeMedia(100f, 60f, true, 170f, 0f)
        val sb = SpannableStringBuilder("\uFFFC\uFFFC" + "\n".repeat(12))
        sb.setSpan(a, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(b, 1, 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val cfg = FlowLayout.Config(contentWidth = 320f, baseFontPx = 20f, mediaGapPx = 13f)
        val page = FlowLayout(FakeMeasurer()).layout(sb, cfg).pages.single()
        val midRows = page.rows.filter { it.y > 65f && it.y < 155f }
        assertTrue("应有右媒体下方的行", midRows.isNotEmpty())
        val rightIv = midRows.first().intervals.firstOrNull { it.x1 > 300f }
        assertTrue("右列应存在: ${midRows.first().intervals}", rightIv != null)
        assertTrue("右媒体结束后右列左缘应扩展到左媒体右缘+安全边(105)，不留死带，实际=${rightIv!!.x0}", rightIv.x0 in 104.5f..106.0f)
    }

    @Test
    fun textAfterSecondMediaGoesToRightColumnNotGap() {
        // [左大图][窄缝][右小图] 后打字：文字应进入右小图右侧列，不能从窄缝排起（A1 截图 bug）
        val a = FakeMedia(100f, 160f, true, 0f, 0f)
        val b = FakeMedia(100f, 80f, true, 170f, 0f)
        val sb = SpannableStringBuilder("\uFFFC\uFFFCabc")
        sb.setSpan(a, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(b, 1, 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val cfg = FlowLayout.Config(contentWidth = 320f, baseFontPx = 20f, mediaGapPx = 13f, textMediaGapPx = 5f)
        val page = FlowLayout(FakeMeasurer()).layout(sb, cfg).pages.single()
        val row = page.rows.first { it.y == 0f }
        assertTrue("第0行应有文字", row.glyphs.isNotEmpty())
        for (g in row.glyphs) {
            assertTrue("媒体后文字应在右列 x≥275，实际 x=${g.x}", g.x >= 274.5f)
            assertTrue("不能压到第二个媒体", g.x >= 270f)
        }
    }

    @Test
    fun textAfterMiddleMediaKeepsRightColumnOnWrappedLines() {
        // 媒体在中间：光标在媒体右侧输入，第一行到右边列后，自动换行仍必须留在右列，不能又跑回左列
        val m = FakeMedia(100f, 80f, true, 100f, 0f)
        val sb = SpannableStringBuilder("\uFFFC" + "a".repeat(40))
        sb.setSpan(m, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val c = FlowLayout.Config(contentWidth = 300f, baseFontPx = 10f, mediaGapPx = 10f, textMediaGapPx = 2f)
        val page = FlowLayout(FakeMeasurer()).layout(sb, c).pages.single()
        val textRows = page.rows.filter { it.glyphs.isNotEmpty() }
        assertTrue("应有自动换行后的第二行", textRows.size >= 2)
        for (r in textRows) {
            for (g in r.glyphs) {
                assertTrue("媒体右侧文字换行后仍在右列，x=${g.x}, y=${r.y}", g.x >= 200f)
            }
        }
    }

    @Test
    fun tinyGapBetweenMediaIsNotUsedForText() {
        // 两张并排媒体之间只有几像素缝：不能把文字塞进缝里溢出
        val a = FakeMedia(100f, 80f, true, 0f, 0f)
        val b = FakeMedia(100f, 80f, true, 106f, 0f)
        val sb = SpannableStringBuilder("\uFFFC\uFFFC" + "a".repeat(20))
        sb.setSpan(a, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(b, 1, 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val c = FlowLayout.Config(contentWidth = 300f, baseFontPx = 10f, mediaGapPx = 10f, textMediaGapPx = 2f)
        val page = FlowLayout(FakeMeasurer()).layout(sb, c).pages.single()
        for (r in page.rows) for (g in r.glyphs) {
            assertTrue("不能排进 100..106 的极窄缝，x=${g.x}", g.x >= 205f)
        }
    }

    @Test
    fun textAfterRightEdgeMediaDropsBelowMediaInsteadOfLeftColumn() {
        val m = FakeMedia(100f, 80f, true, 200f, 0f)
        val sb = SpannableStringBuilder("\uFFFCabc")
        sb.setSpan(m, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val c = FlowLayout.Config(contentWidth = 300f, baseFontPx = 10f, mediaGapPx = 10f, textMediaGapPx = 2f)
        val page = FlowLayout(FakeMeasurer()).layout(sb, c).pages.single()
        val glyphs = page.rows.flatMap { it.glyphs }
        assertEquals(3, glyphs.size)
        for (r in page.rows) for (g in r.glyphs) assertTrue("媒体在最右时，后面的文字应在媒体下方，y 实际=${r.y}", r.y >= 80f - 0.01f)
    }

    @Test
    fun leftTextWrapsInLeftColumnInsteadOfSpillingToRightOfMiddleMedia() {
        // 媒体在中间，左侧先有一长段文字：写满左栏应在左栏下一行继续，不能挤到媒体右边
        val m = FakeMedia(100f, 160f, true, 100f, 0f)
        val sb = SpannableStringBuilder("a".repeat(20) + "\uFFFC")
        sb.setSpan(m, 20, 21, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val c = FlowLayout.Config(contentWidth = 300f, baseFontPx = 10f, mediaGapPx = 10f, textMediaGapPx = 2f)
        val page = FlowLayout(FakeMeasurer()).layout(sb, c).pages.single()
        val glyphs = page.rows.flatMap { it.glyphs }
        assertEquals(20, glyphs.size)
        for (g in glyphs) assertTrue("左栏文字不应出现在媒体右边，x=${g.x}", g.x <= 100f)
    }

    @Test
    fun textBelowMediaGetsSameVerticalGapAsLineSpacingAbove() {
        val m = FakeMedia(300f, 80f, true, 0f, 0f)
        val sb = SpannableStringBuilder("\uFFFCabc")
        sb.setSpan(m, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val c = FlowLayout.Config(contentWidth = 300f, baseFontPx = 10f, mediaGapPx = 10f, textMediaGapPx = 2f, lineSpacingExtra = 6f)
        val page = FlowLayout(FakeMeasurer()).layout(sb, c).pages.single()
        val glyphs = page.rows.flatMap { it.glyphs }
        assertTrue(glyphs.isNotEmpty())
        for (g in glyphs) assertTrue("媒体下文字应留 6px 与上方行距一致，rowY=${page.rows.first { it.glyphs.isNotEmpty() }.y}", page.rows.first { it.glyphs.isNotEmpty() }.y >= 86f - 0.01f)
    }

    @Test
    fun fullWidthMediaAtOffsetBlocksBothSidesAndLeavesNoWritableSlit() {
        val m = FakeMedia(300f, 80f, true, 120f, 0f)
        val sb = SpannableStringBuilder("\uFFFCabc")
        sb.setSpan(m, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val c = FlowLayout.Config(contentWidth = 300f, baseFontPx = 10f, mediaGapPx = 10f, textMediaGapPx = 2f)
        val page = FlowLayout(FakeMeasurer()).layout(sb, c).pages.single()
        val glyphs = page.rows.flatMap { it.glyphs }
        assertEquals(3, glyphs.size)
        for (r in page.rows) for (g in r.glyphs) assertTrue("满宽媒体后文字应落到下方，y=${r.y}", r.y >= 80f)
        assertEquals(0f, page.placements.single().x, 0.01f)
    }

}
