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
        val ga = GlyphAdjust(spaceBeforeEm = 0.5f, spaceAfterEm = 0.5f, offsetXEm = 0.2f, offsetYEm = -0.3f, pitchDeg = 25f, rotationDeg = -15f)
        val a = article(TextStyle(glyphAdjust = ga))
        val page = ArticleLayout.layout(a, 0, StreamLayoutConfig(200f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f), M())
        val line = page.stream(StreamId("main"))!!.lines.single()
        val g0 = line.glyphs[0]
        val g1 = line.glyphs[1]
        // fs=10px: before=5, after=5, dx=2, dy=-3；a 的视觉 x=0+5+2，b 从 0+5+10+5=20 开始
        assertEquals(7f, g0.x, 0.01f)
        assertEquals(20f, g1.x, 0.01f)
        assertEquals(-3f, g0.baselineShiftY, 0.01f)
        assertEquals(25f, g0.pitchDeg, 0.01f)
        assertEquals(-15f, g0.rotationDeg, 0.01f)
        assertEquals(0f, g1.baselineShiftY, 0.01f)
        // 上下偏移不撑行高：行高与无调整时一致
        val plain = ArticleLayout.layout(article(TextStyle()), 0, StreamLayoutConfig(200f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f), M())
        assertEquals(plain.stream(StreamId("main"))!!.lines.single().height, line.height, 0.01f)
    }

    @Test
    fun spacingDoesNotChangeLineBreaks() {
        val b = BlockId("t0")
        val a = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(
                b, "abc",
                spans = listOf(TextSpan(0, 3, TextStyle(glyphAdjust = GlyphAdjust(spaceAfterEm = 0.5f))))
            )),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val page = ArticleLayout.layout(a, 0, StreamLayoutConfig(25f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f), M())
        val lines = page.stream(StreamId("main"))!!.lines
        // 原宽度 10+10 能放第一行，第三个字换行；加字符间距后行判定不变
        assertEquals(2, lines.size)
        assertEquals(2, lines[0].glyphs.size)
        assertEquals(1, lines[1].glyphs.size)
        assertEquals(0f, lines[0].glyphs[0].x, 0.01f)
        assertEquals(15f, lines[0].glyphs[1].x, 0.01f)
    }

    @Test
    fun closingPunctuationHangsToPreviousLineWhenEnabled() {
        val b = BlockId("t1")
        val a = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, "ab。")),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val cfgOn = StreamLayoutConfig(25f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f, punctuationHangEnabled = true)
        val on = ArticleLayout.layout(a, 0, cfgOn, M()).stream(StreamId("main"))!!.lines
        assertEquals(1, on.size)
        assertEquals(3, on[0].glyphs.size)
        val cfgOff = StreamLayoutConfig(25f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f, punctuationHangEnabled = false)
        val off = ArticleLayout.layout(a, 0, cfgOff, M()).stream(StreamId("main"))!!.lines
        assertEquals(2, off.size)
        assertEquals(2, off[0].glyphs.size)
        assertEquals(1, off[1].glyphs.size)
    }

    @Test
    fun defaultGlyphAdjustAppliesWhenNoSpanOverride() {
        val a = article(TextStyle())
        val cfg = StreamLayoutConfig(200f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f,
            defaultGlyphAdjust = GlyphAdjust(spaceAfterEm = 0.5f))
        val line = ArticleLayout.layout(a, 0, cfg, M()).stream(StreamId("main"))!!.lines.single()
        assertEquals(0f, line.glyphs[0].x, 0.01f)
        assertEquals(15f, line.glyphs[1].x, 0.01f)
    }

    @Test
    fun glyphDefaultsAreIndependentForUpperLowerAndHan() {
        val a = article(TextStyle())
        val block = BlockId("t0")
        val article2 = Article(
            id = "a2",
            blocks = mapOf(block to TextBlock(block, "Aa汉")),
            logicalOrder = listOf(block),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(block))),
            mediaPlacements = emptyMap()
        )
        val defaults = com.sideroca.shinian.core.model.GlyphDefaults(
            mapOf(
                com.sideroca.shinian.core.model.GlyphCategory.UPPER to GlyphAdjust(spaceAfterEm = 0.5f),
                com.sideroca.shinian.core.model.GlyphCategory.LOWER to GlyphAdjust(spaceAfterEm = 0.2f),
                com.sideroca.shinian.core.model.GlyphCategory.HAN to GlyphAdjust(spaceAfterEm = 0.1f)
            )
        )
        val cfg = StreamLayoutConfig(300f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f, glyphDefaults = defaults)
        val line = ArticleLayout.layout(article2, 0, cfg, M()).stream(StreamId("main"))!!.lines.single()
        assertEquals(0f, line.glyphs[0].x, 0.01f)
        assertEquals(15f, line.glyphs[1].x, 0.01f)
        assertEquals(27f, line.glyphs[2].x, 0.01f)
        // 单个字 span 覆盖类别默认
        val overrideArticle = article2.copy(
            blocks = mapOf(block to TextBlock(block, "Aa汉", spans = listOf(TextSpan(0, 1, TextStyle(glyphAdjust = GlyphAdjust(spaceBeforeEm = 0.2f))))))
        )
        val line2 = ArticleLayout.layout(overrideArticle, 0, cfg, M()).stream(StreamId("main"))!!.lines.single()
        assertEquals(2f, line2.glyphs[0].x, 0.01f)
        assertEquals(12f, line2.glyphs[1].x, 0.01f)
    }

    @Test
    fun perCodePointDefaultOverridesCategory() {
        val block = BlockId("t2")
        val article2 = Article(
            id = "a3",
            blocks = mapOf(block to TextBlock(block, "汉字")),
            logicalOrder = listOf(block),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(block))),
            mediaPlacements = emptyMap()
        )
        val defaults = com.sideroca.shinian.core.model.GlyphDefaults(
            byCategory = mapOf(com.sideroca.shinian.core.model.GlyphCategory.HAN to GlyphAdjust(spaceAfterEm = 0.1f)),
            byCodePoint = mapOf('汉'.code to GlyphAdjust(spaceAfterEm = 0.5f))
        )
        val cfg = StreamLayoutConfig(300f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f, glyphDefaults = defaults)
        val line = ArticleLayout.layout(article2, 0, cfg, M()).stream(StreamId("main"))!!.lines.single()
        assertEquals(15f, line.glyphs[1].x, 0.01f)
    }

    @Test
    fun glyphCategoryClassification() {
        assertEquals(com.sideroca.shinian.core.model.GlyphCategory.UPPER, com.sideroca.shinian.core.model.GlyphCategory.of('A'.code))
        assertEquals(com.sideroca.shinian.core.model.GlyphCategory.LOWER, com.sideroca.shinian.core.model.GlyphCategory.of('a'.code))
        assertEquals(com.sideroca.shinian.core.model.GlyphCategory.HAN, com.sideroca.shinian.core.model.GlyphCategory.of('汉'.code))
        assertEquals(com.sideroca.shinian.core.model.GlyphCategory.DIGIT, com.sideroca.shinian.core.model.GlyphCategory.of('7'.code))
        assertEquals(com.sideroca.shinian.core.model.GlyphCategory.CJK_PUNCT, com.sideroca.shinian.core.model.GlyphCategory.of('。'.code))
        assertEquals(com.sideroca.shinian.core.model.GlyphCategory.LATIN_PUNCT, com.sideroca.shinian.core.model.GlyphCategory.of(','.code))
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

    @Test
    fun previewGlyphAdjustCommitsOneUndoStepAndCancelRestores() {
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
            CaretPosition(0, StreamId("main"), b, 0, com.sideroca.shinian.core.layout.CaretAffinity.UPSTREAM),
            CaretPosition(0, StreamId("main"), b, 2, com.sideroca.shinian.core.layout.CaretAffinity.DOWNSTREAM)
        )
        assertTrue(s.previewGlyphAdjust(GlyphAdjust(0.1f, 0f, 0f, 0f)))
        assertTrue(s.previewGlyphAdjust(GlyphAdjust(0.2f, 0f, 0f, 0f)))
        assertTrue(s.commitGlyphAdjustPreview())
        assertEquals(0.2f, (s.article.blocks[b] as TextBlock).spans.single().style.glyphAdjust!!.spaceBeforeEm, 0.01f)
        assertTrue(s.undo())
        assertTrue((s.article.blocks[b] as TextBlock).spans.isEmpty())
        // 取消预览：改回原样且不进撤销
        assertTrue(s.previewGlyphAdjust(GlyphAdjust(0.3f, 0f, 0f, 0f)))
        s.cancelGlyphAdjustPreview()
        assertTrue((s.article.blocks[b] as TextBlock).spans.isEmpty())
    }
}
