package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.layout.ArticleLayout
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextMetrics
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.InlineObject
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InlineObjectInsertTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
    }

    private fun session(text: String, offset: Int): EditorSession {
        val b = BlockId("t0")
        val a = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, text)),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        return EditorSession(a, CaretPosition(0, StreamId("main"), b, offset))
    }

    @Test
    fun insertFormulaAddsInlineObjectAndLayoutUsesIt() {
        val s = session("hello", 5)
        assertTrue(s.insertInlineObject("math", mapOf("latex" to "x^2", "display" to "0"), 24f, -14f, 4f, '\uE001'))
        assertTrue(s.article.validate().toString(), s.article.validate().isEmpty())
        val b = s.article.blocks[BlockId("t0")] as TextBlock
        assertEquals("hello\uE001", b.text)
        assertEquals("math", b.objects.single().kind)
        assertEquals(24f, b.objects.single().width, 0.01f)
        val page = ArticleLayout.layout(
            s.article, 0,
            StreamLayoutConfig(300f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f), M()
        )
        val line = page.stream(StreamId("main"))!!.lines.single()
        assertTrue(line.glyphs.any { it.inlineObjectId != null && it.width == 24f })
        assertTrue(s.undo())
        assertEquals("hello", (s.article.blocks[BlockId("t0")] as TextBlock).text)
    }

    @Test
    fun insertAudioLeavesCaretOnRightSideOfCapsule() {
        val s = session("hello", 5)
        assertTrue(
            s.insertInlineObject(
                "audio", mapOf("path" to "/tmp/a.m4a", "title" to "语音"),
                170f, -14f, 4f, '\uE004'
            )
        )
        val b = BlockId("t0")
        val block = s.article.blocks[b] as TextBlock
        assertEquals("hello\uE004", block.text)
        assertEquals(6, s.caret!!.offsetInBlock)
        val page = ArticleLayout.layout(
            s.article, 0,
            StreamLayoutConfig(300f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f), M()
        )
        val line = page.stream(StreamId("main"))!!.lines.single()
        val objGlyph = line.glyphs.first { it.inlineObjectId != null }
        val geo = page.resolveCaret(s.caret!!)!!
        assertEquals(objGlyph.x + objGlyph.width, geo.x, 0.01f)
        assertTrue(geo.x > objGlyph.x)
    }

    @Test
    fun foldSelectionReplacesSelectedTextAndStoresHiddenPayload() {
        val s = session("hello", 1)
        val b = BlockId("t0")
        s.setSelection(
            CaretPosition(0, StreamId("main"), b, 1, com.sideroca.shinian.core.layout.CaretAffinity.UPSTREAM),
            CaretPosition(0, StreamId("main"), b, 4, com.sideroca.shinian.core.layout.CaretAffinity.DOWNSTREAM)
        )
        assertTrue(s.foldSelection("标题", 80f, -14f, 4f))
        assertTrue(s.article.validate().toString(), s.article.validate().isEmpty())
        val block = s.article.blocks[b] as TextBlock
        assertEquals("h\uE000o", block.text)
        val obj = block.objects.single()
        assertEquals("fold", obj.kind)
        assertEquals("ell", obj.payload["hidden"])
        assertEquals("标题", obj.payload["title"])
        assertTrue(s.undo())
        assertEquals("hello", (s.article.blocks[b] as TextBlock).text)
        assertTrue((s.article.blocks[b] as TextBlock).objects.isEmpty())
    }

    @Test
    fun foldSelectionRejectsSelectionPartiallyOverlappingExistingFold() {
        val b = BlockId("t0")
        val fold = InlineObject(
            BlockId("f0"), 1, 3, 60f, -12f, 3f, "fold",
            mapOf("hidden" to "隐藏内容", "title" to "旧折叠")
        )
        val a = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, "a\uE000\uE000b", objects = listOf(fold))),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(a, CaretPosition(0, StreamId("main"), b, 0))
        s.setSelection(
            CaretPosition(0, StreamId("main"), b, 0, com.sideroca.shinian.core.layout.CaretAffinity.UPSTREAM),
            CaretPosition(0, StreamId("main"), b, 2, com.sideroca.shinian.core.layout.CaretAffinity.DOWNSTREAM)
        )
        assertTrue(!s.foldSelection("新折叠", 80f, -14f, 4f))
        val block = s.article.blocks[b] as TextBlock
        assertEquals("a\uE000\uE000b", block.text)
        assertEquals(1, block.objects.size)
        assertEquals("fold", block.objects.single().kind)
    }
}
