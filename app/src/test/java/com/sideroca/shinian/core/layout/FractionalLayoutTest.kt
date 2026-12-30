package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextSpan
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 阶段 2：小数行、同带不同字号、精确 fallback/连续边界。 */
class FractionalLayoutTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
            TextMetrics(10f, -fontSizePx, fontSizePx * 0.3f)
    }

    private val measurer = M()
    private val baseCfg = StreamLayoutConfig(
        contentWidth = 300f, baseFontPx = 10f, lineSpacingMultiplier = 1.13f, lineSpacingExtra = 0f,
        textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f
    )
    private val newCfg = baseCfg.copy(layoutMode = LayoutMode.POLYGON_V2)

    @Test
    fun fractionalLineHeightAndYAreNotRounded() {
        val b = BlockId("b")
        val text = "a".repeat(60)
        val article = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, text, spans = listOf(TextSpan(0, text.length, TextStyle(fontScale = 1.37f))))),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        // 字宽固定 10：每行 30 字；行高 = (13.7 + 4.11) * 1.13 = 20.1253...
        val page = ArticleLayout.layout(article, 0, newCfg, measurer)
        val lines = page.stream(StreamId("main"))!!.lines
        assertEquals(2, lines.size)
        val expectedH = (13.7f + 13.7f * 0.3f) * 1.13f
        assertEquals(expectedH, lines[0].height, 0.001f)
        assertEquals(0f, lines[0].y, 0f)
        assertEquals(expectedH, lines[1].y, 0.001f)
        assertEquals(lines[0].bottom, lines[1].y, 0f)
        // 绝不能出现 roundToInt 后的 20/21 之类漂移。
        assertTrue(lines[0].height != 20f && lines[0].height != 21f)
    }

    @Test
    fun sameHorizontalBandDifferentFontSizesKeepIndependentLineRhythms() {
        val m = BlockId("m"); val l = BlockId("l"); val r = BlockId("r")
        val article = Article(
            id = "a",
            blocks = mapOf(
                m to MediaBlock(m, MediaKind.IMAGE),
                l to TextBlock(l, "L".repeat(30), spans = listOf(TextSpan(0, 30, TextStyle(fontScale = 1f)))),
                r to TextBlock(r, "R".repeat(30), spans = listOf(TextSpan(0, 30, TextStyle(fontScale = 2f))))
            ),
            logicalOrder = listOf(l, m, r),
            streams = listOf(
                TextStream(StreamId("left"), 0, StreamAnchor(1f, 1f), listOf(l)),
                TextStream(StreamId("right"), 0, StreamAnchor(299f, 1f), listOf(r))
            ),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 0f, 100f, 80f))
        )
        val page = ArticleLayout.layout(article, 0, newCfg, measurer)
        val left = page.stream(StreamId("left"))!!.lines
        val right = page.stream(StreamId("right"))!!.lines
        assertTrue(left.size >= 2 && right.size >= 1)
        // 左 10px 字行高 13*1.13=14.69；右 20px 字行高 26*1.13=29.38。
        assertEquals(14.69f, left[0].height, 0.001f)
        assertEquals(29.38f, right[0].height, 0.01f)
        assertEquals(0f, left[0].y, 0f)
        assertEquals(0f, right[0].y, 0f)
        assertEquals(14.69f, left[1].y, 0.01f)
        // 同一 y 带（y=10）左右各自命中不同流。
        val lh = page.caretForClick(20f, 10f)!!
        val rh = page.caretForClick(220f, 10f)!!
        assertEquals(StreamId("left"), lh.streamId)
        assertEquals(StreamId("right"), rh.streamId)
    }

    @Test
    fun fallbackStartsAtExactFractionalPendingMinY() {
        val m = BlockId("m"); val b = BlockId("b")
        val article = Article(
            id = "a",
            blocks = mapOf(
                m to MediaBlock(m, MediaKind.IMAGE),
                b to TextBlock(b, "a".repeat(220))
            ),
            logicalOrder = listOf(m, b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 45.25f, 100f, 10f))
        )
        val page = ArticleLayout.layout(article, 0, newCfg, measurer)
        assertTrue(page.issues.toString(), page.issues.isEmpty())
        val all = page.streams.flatMap { it.lines }.sortedBy { it.y }
        // 顶部整行区止于 media y=45.25：行高 14.69，行顶 0,14.69,29.38；第 4 行 top=44.07 < 44.75 可起行，
        // bottom=58.76 > 45.25 触发软越界，pendingMinY 精确等于 58.76（不是 45.25/对齐网格）。
        val topLines = all.filter { it.y < 45.25f }
        assertTrue(topLines.isNotEmpty())
        val soft = topLines.last()
        assertTrue(soft.softOverflow)
        assertEquals(44.07f, soft.y, 0.01f)
        assertEquals(58.76f, soft.bottom, 0.01f)
        // 续排的下一行应从精确 pendingMinY 开始（或在更晚区域顶，但不得是其整数近似）。
        val next = all.filter { it.y >= soft.bottom - 0.01f }.minByOrNull { it.y }
        assertTrue(next != null)
        assertEquals(soft.bottom, next!!.y, 0.01f)
        assertTrue("行高不能被取整成 15/14", kotlin.math.abs(next.height - 14.69f) < 0.01f)
    }

    @Test
    fun mixedFontSizesWithinOneLineUseActualLineHeightInNewMode() {
        val b = BlockId("mix")
        val block = TextBlock(
            id = b,
            text = "ab",
            spans = listOf(TextSpan(0, 1, TextStyle(fontScale = 2f)))
        )
        val article = Article(
            id = "a",
            blocks = mapOf(b to block),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val line = ArticleLayout.layout(article, 0, newCfg, measurer)
            .stream(StreamId("main"))!!.lines.single()
        assertEquals(10f, line.glyphs[0].width, 0.01f)
        assertEquals(10f, line.glyphs[1].width, 0.01f)
        assertEquals(26f * 1.13f, line.height, 0.01f)
    }
}
