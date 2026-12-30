package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.layout.ArticleLayout
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextMetrics
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.GlyphAdjust
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextSpan
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 选区高亮矩形：跨行无缝、行内空隙连续、整行选中延伸右缘。 */
class SelectionHighlightTest {

    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
            TextMetrics(10f, -10f, 3f)
    }

    private fun cfg(width: Float) = StreamLayoutConfig(
        contentWidth = width, baseFontPx = 10f, lineSpacingMultiplier = 1f, lineSpacingExtra = 0f,
        textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f
    )

    private fun article(text: String, spaced: Boolean = false): Article {
        val b = BlockId("b")
        val spans = if (spaced) {
            listOf(TextSpan(0, text.length, TextStyle(glyphAdjust = GlyphAdjust(spaceAfterEm = 0.5f))))
        } else emptyList()
        return Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, text, spans = spans)),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
    }

    @Test
    fun multiLineSelectionIsSeamlessAndFillsIntraLineGlyphGaps() {
        val a = article("abcdef", spaced = true)
        val page = ArticleLayout.layout(a, 0, cfg(30f), M())
        val lines = page.stream(StreamId("main"))!!.lines
        assertEquals(2, lines.size)
        // 字符宽度 10 + 0.5em 间距 → 同排字形之间有空隙；选中 bcde。
        val g1b = lines[0].glyphs[1]
        val g1c = lines[0].glyphs[2]
        val g2d = lines[1].glyphs[0]
        val g2e = lines[1].glyphs[1]
        val rects = SelectionHighlight.rects(a, page, listOf(TextSelectionRange(BlockId("b"), 1, 5)))
        assertEquals(2, rects.size)
        val r1 = rects[0]
        val r2 = rects[1]
        // 第一行从 b 左缘连续覆盖到 c 右缘：中间字距空隙被填满（形成 1 条矩形而不是 2 条）。
        assertEquals(g1b.x, r1.left, 0.01f)
        assertEquals(g1c.x + g1c.width, r1.right, 0.01f)
        assertTrue("行内空隙应合并为一条连续矩形", r1.width > g1b.width + g1c.width)
        assertEquals(lines[0].y, r1.top, 0.01f)
        assertEquals(lines[0].bottom, r1.bottom, 0.01f)
        // 第二行 d、e
        assertEquals(g2d.x, r2.left, 0.01f)
        assertEquals(g2e.x + g2e.width, r2.right, 0.01f)
        assertEquals(lines[1].y, r2.top, 0.01f)
        assertEquals(lines[1].bottom, r2.bottom, 0.01f)
        // 相邻选中行上下相接，不留白缝。
        assertTrue("行间不能有白缝", r1.verticallyTouches(r2))
        assertEquals("行间应正好相接", r1.bottom, r2.top, 0.01f)
    }

    @Test
    fun fullLineSelectionExtendsToRightEdge() {
        val a = article("abcdef")
        val page = ArticleLayout.layout(a, 0, cfg(45f), M())
        val lines = page.stream(StreamId("main"))!!.lines
        assertEquals(2, lines.size)
        assertEquals(4, lines[0].glyphs.size)
        // 第一行 4 个字只到 x=40，行右缘是 45；整行选中应延伸到 45。
        val rects = SelectionHighlight.rects(a, page, listOf(TextSelectionRange(BlockId("b"), 0, 4)))
        assertEquals(1, rects.size)
        val r = rects[0]
        assertEquals(0f, r.left, 0.01f)
        assertEquals("整行选中应延伸到行排版右缘", 45f, r.right, 0.01f)
        assertEquals(lines[0].x1, r.right, 0.01f)
    }

    @Test
    fun partialLineSelectionEndsAtLastSelectedGlyph() {
        val a = article("abcdef")
        val page = ArticleLayout.layout(a, 0, cfg(45f), M())
        val rects = SelectionHighlight.rects(a, page, listOf(TextSelectionRange(BlockId("b"), 1, 3)))
        assertEquals(1, rects.size)
        val r = rects[0]
        assertEquals(10f, r.left, 0.01f)
        assertEquals(30f, r.right, 0.01f)
        assertTrue(r.right < 45f)
    }

    @Test
    fun fullSelectionMergesIntoSingleContinuousBlock() {
        val a = article("abcdef")
        val page = ArticleLayout.layout(a, 0, cfg(30f), M())
        val lines = page.stream(StreamId("main"))!!.lines
        assertEquals(2, lines.size)
        val rects = SelectionHighlight.rects(a, page, listOf(TextSelectionRange(BlockId("b"), 0, 6)))
        assertEquals(1, rects.size)
        val r = rects[0]
        assertEquals(0f, r.left, 0.01f)
        assertEquals(30f, r.right, 0.01f)
        assertEquals(lines[0].y, r.top, 0.01f)
        assertEquals(lines[1].bottom, r.bottom, 0.01f)
        assertTrue(r.height > lines[0].height)
    }

    @Test
    fun emptyLineInsideSelectionIsHighlightedWithoutGap() {
        val a = article("ab\n\ncd")
        val page = ArticleLayout.layout(a, 0, cfg(300f), M())
        val lines = page.stream(StreamId("main"))!!.lines
        assertEquals(3, lines.size)
        assertTrue("中间应有一条空行", lines[1].glyphs.isEmpty())
        val rects = SelectionHighlight.rects(a, page, listOf(TextSelectionRange(BlockId("b"), 0, 6)))
        assertTrue("空行不能被跳过", rects.isNotEmpty())
        // 全选：3 行左右范围一致，应合并成一整块，中间没有空行缺口。
        assertEquals(1, rects.size)
        val r = rects[0]
        assertEquals(lines[0].y, r.top, 0.01f)
        assertEquals(lines[2].bottom, r.bottom, 0.01f)
        assertEquals(lines[0].height + lines[1].height + lines[2].height, r.height, 0.01f)
    }
}
