package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.layout.ArticleLayout
import com.sideroca.shinian.core.layout.CaretPosition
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

class GlyphAdjustTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
    }

    private fun article(style: TextStyle): Article {
        val b = BlockId("t0")
        return Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, "ab", spans = listOf(TextSpan(0, 1, style)))),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
    }

    @Test
    fun spacingChangesAdvanceAndOffsetsChangeVisualBoxOnly() {
        val ga = GlyphAdjust(spaceBeforeEm = 0.5f, spaceAfterEm = 0.5f, offsetXEm = 0.2f, offsetYEm = -0.3f)
        val a = article(TextStyle(glyphAdjust = ga))
        val page = ArticleLayout.layout(a, 0, StreamLayoutConfig(200f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f), M())
        val line = page.stream(StreamId("main"))!!.lines.single()
        val g0 = line.glyphs[0]
        val g1 = line.glyphs[1]
        // fs=10px: before=5, after=5, dx=2, dy=-3；a 的视觉 x=0+5+2，b 从 0+5+10+5=20 开始
        assertEquals(7f, g0.x, 0.01f)
        assertEquals(20f, g1.x, 0.01f)
        assertEquals(-3f, g0.baselineShiftY, 0.01f)
        assertEquals(0f, g1.baselineShiftY, 0.01f)
        // 上下偏移不撑行高：行高与无调整时一致
        val plain = ArticleLayout.layout(article(TextStyle()), 0, StreamLayoutConfig(200f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f), M())
        assertEquals(plain.stream(StreamId("main"))!!.lines.single().height, line.height, 0.01f)
    }

    @Test
    fun applyGlyphAdjustBatchToSelectionAndUndo() {
        val b = BlockId("t0")
        val a = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, "abcd")),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(a, CaretPosition(0, StreamId("main"), b, 0))
        s.setSelection(
            CaretPosition(0, StreamId("main"), b, 1, com.sideroca.shinian.core.layout.CaretAffinity.UPSTREAM),
            CaretPosition(0, StreamId("main"), b, 3, com.sideroca.shinian.core.layout.CaretAffinity.DOWNSTREAM)
        )
        val adj = GlyphAdjust(0.2f, 0.3f, 0.1f, 0.4f)
        assertTrue(s.applyGlyphAdjust(adj))
        val block = s.article.blocks[b] as TextBlock
        assertEquals(1, block.spans.size)
        assertEquals(1, block.spans.single().start)
        assertEquals(3, block.spans.single().end)
        assertEquals(adj, block.spans.single().style.glyphAdjust)
        assertTrue(s.undo())
        assertTrue((s.article.blocks[b] as TextBlock).spans.isEmpty())
    }
}
