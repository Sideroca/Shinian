package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.media.MediaInsertionAnchorResolver
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.InlineObject
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #11 标点回挂：只视觉挂出、不计排版宽度，不影响下一行/媒体避让/光标槽。 */
class PunctuationHangLayoutTest {

    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
            TextMetrics(10f, -10f, 3f)
    }

    private val cfg = StreamLayoutConfig(
        contentWidth = 25f, baseFontPx = 10f, lineSpacingMultiplier = 1f, lineSpacingExtra = 0f,
        textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f,
        punctuationHangEnabled = true
    )

    private fun article(block: TextBlock): Article {
        val id = block.id
        return Article(
            id = "a",
            blocks = mapOf(id to block),
            logicalOrder = listOf(id),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(id))),
            mediaPlacements = emptyMap()
        )
    }

    private fun layout(text: String): PageLayoutResult =
        ArticleLayout.layout(
            article(TextBlock(BlockId("b"), text)),
            0,
            cfg,
            M()
        )

    @Test
    fun hangingPunctuationDoesNotShiftNextLineOrInflateLineBox() {
        val page = layout("ab。cd。")
        val lines = page.stream(StreamId("main"))!!.lines
        assertEquals(2, lines.size)
        val l1 = lines[0]
        val l2 = lines[1]
        assertEquals(3, l1.glyphs.size)
        assertFalse(l1.glyphs[0].hang)
        assertFalse(l1.glyphs[1].hang)
        assertTrue("行尾句号应标记为视觉回挂", l1.glyphs[2].hang)
        assertEquals(20f, l1.glyphs[2].x, 0.01f)
        assertEquals("回挂不扩大行排版宽度", 25f, l1.x1, 0.01f)
        assertEquals(3, l1.endOffset)

        assertEquals("下一行从回挂标点之后开始", 3, l2.startOffset)
        assertEquals(0f, l2.glyphs[0].x, 0.01f)
        assertEquals(3, l2.glyphs[0].from)
        assertEquals(10f, l2.glyphs[1].x, 0.01f)
        assertTrue(l2.glyphs[2].hang)
        assertEquals("相邻行仍紧贴上一行 bottom", l1.bottom, l2.y, 0.01f)
        assertEquals("下一行也没有继承挂出宽度", 25f, l2.x1, 0.01f)
    }

    @Test
    fun multipleLinesWithHangKeepIndependentWrapping() {
        val page = layout("ab。cd。ef")
        val lines = page.stream(StreamId("main"))!!.lines
        assertEquals(3, lines.size)
        assertEquals(0, lines[0].startOffset); assertEquals(3, lines[0].endOffset)
        assertEquals(3, lines[1].startOffset); assertEquals(6, lines[1].endOffset)
        assertEquals(6, lines[2].startOffset); assertEquals(8, lines[2].endOffset)
        assertEquals("结尾行不应被前一行挂出宽度挤窄", listOf(0f, 10f), lines[2].glyphs.map { it.x })
        assertEquals(lines[1].bottom, lines[2].y, 0.01f)
    }

    @Test
    fun consecutiveHangingPunctuationIsCappedToOneGlyphAndNextLineStaysNormal() {
        val page = layout("ab。。")
        val lines = page.stream(StreamId("main"))!!.lines
        // Q11 回归：一行只允许挂出一个标点宽度；第二个句号回到下一行正常排版。
        assertEquals(2, lines.size)
        val line = lines[0]
        assertEquals(3, line.glyphs.size)
        assertTrue(line.glyphs[2].hang)
        assertEquals(20f, line.glyphs[2].x, 0.01f)
        assertEquals("挂出槽最多一个标点宽", 10f, line.glyphs[2].width, 0.01f)
        assertEquals(25f, line.x1, 0.01f)
        val next = lines[1]
        assertEquals(3, next.startOffset)
        assertEquals(1, next.glyphs.size)
        assertFalse(next.glyphs[0].hang)
        assertEquals(0f, next.glyphs[0].x, 0.01f)
        assertEquals("下一行不能继承挂出宽度/额外空间", 25f, next.x1, 0.01f)

        val sid = StreamId("main")
        val bid = BlockId("b")
        for (off in listOf(1, 2, 3)) {
            for (slot in page.caretSlots(sid, bid, off)) {
                assertTrue("光标槽不能跟随挂出标点漂到排版右缘外：off=$off x=${slot.x}", slot.x <= line.x1 + 0.01f)
                assertTrue(slot.x >= line.x0 - 0.01f)
            }
        }
    }

    @Test
    fun hangingAtParagraphEndKeepsEndCaretInsideContentEdge() {
        val page = layout("ab。")
        val line = page.stream(StreamId("main"))!!.lines.single()
        val sid = StreamId("main")
        val bid = BlockId("b")
        val endPos = CaretPosition(0, sid, bid, 3, CaretAffinity.UPSTREAM)
        val geo = page.resolveCaret(endPos)
        assertNotNull(geo)
        assertTrue("段末光标也不应超出排版右缘", geo!!.x <= line.x1 + 0.01f)

        // 媒体插入锚点用行的排版宽度，不因挂出标点向右扩大。
        val ctx = MediaInsertionAnchorResolver.resolve(page, endPos, 25f)
        assertNotNull(ctx)
        assertTrue(ctx!!.anchor.lineRight <= 25f + 0.01f)
        assertTrue(ctx.anchor.caretX <= 25f + 0.01f)
        assertFalse("回挂标点不算两个真实字形之间", ctx.anchor.isBetweenGlyphs)
    }

    @Test
    fun hangingPunctuationDoesNotPullFollowingInlineObjectOntoSameLine() {
        val placeholder = '\uE004'
        val block = TextBlock(
            id = BlockId("b"),
            text = "ab。$placeholder",
            objects = listOf(
                InlineObject(
                    id = BlockId("o"), start = 3, end = 4, kind = "audio",
                    width = 20f, ascent = -10f, descent = 3f, payload = emptyMap()
                )
            )
        )
        val page = ArticleLayout.layout(article(block), 0, cfg, M())
        val lines = page.stream(StreamId("main"))!!.lines
        assertEquals(2, lines.size)
        assertEquals(3, lines[0].endOffset)
        assertEquals(BlockId("o"), lines[1].glyphs.first().inlineObjectId)
        assertEquals(0f, lines[1].glyphs.first().x, 0.01f)
    }
}
