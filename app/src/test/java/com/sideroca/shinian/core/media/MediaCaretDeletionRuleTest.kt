package com.sideroca.shinian.core.media

import com.sideroca.shinian.core.layout.*
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.StreamId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 光标删除媒体纯 JVM 规则：贴边且中间无文字/对象才删，不看媒体高度/是否独占一行。 */
class MediaCaretDeletionRuleTest {
    private fun line(
        sid: StreamId, row: Int, x0: Float, x1: Float, y: Float, h: Float,
        glyphs: List<GlyphBox>, blockId: BlockId, start: Int, end: Int
    ) = LineBox(
        pageIndex = 0, streamId = sid, rowIndex = row, x0 = x0, x1 = x1,
        y = y, height = h, baseline = y + h - 5f, glyphs = glyphs,
        blockId = blockId, startOffset = start, endOffset = end,
        isGhost = glyphs.isEmpty()
    )

    private fun page(
        media: List<Pair<BlockId, MediaPlacement>>,
        streams: List<StreamLayoutResult>,
        regions: List<TextRegion>
    ): PageLayoutResult = PageLayoutResult(
        0, StreamLayoutConfig(300f, 10f, textMediaGapPx = 5f, minTextWidth = 7f),
        regions, streams, media.map { PageMedia(it.first, it.second) },
        emptyList(), TextMetrics(0f, -10f, 3f)
    )

    @Test
    fun caretRightOfTallMediaWithTextFurtherRightReturnsMedia() {
        // 媒体高 200（不是一行高），光标所在行只有 20 高：不得按“媒体独占一行/媒体高度”排除。
        val m = BlockId("m")
        val b = BlockId("b")
        val right = StreamId("right")
        val g = GlyphBox(b, 0, 1, 105f, 10f, -10f, 3f)
        val l = line(right, 0, 105f, 300f, 100f, 20f, listOf(g), b, 0, 1)
        val region = TextRegion(105f, 300f, 0f, 200f)
        val p = page(
            listOf(m to MediaPlacement(0, 0f, 0f, 100f, 200f)),
            listOf(StreamLayoutResult(right, region, listOf(l))),
            listOf(region)
        )
        // 光标在 media 右边紧邻处（offset=0），即使更右边还有文字 "a"
        val caret = CaretPosition(0, right, b, 0, rowHint = 0)
        assertEquals(m, MediaCaretDeletionRule.adjacentMedia(p, caret, MediaDeleteDirection.BACKWARD))
    }

    @Test
    fun glyphBetweenMediaAndCaretRejectsMediaDeletion() {
        val m = BlockId("m")
        val b = BlockId("b")
        val textBlock = BlockId("txt")
        val left = StreamId("left")
        val caretStream = StreamId("c")
        val textGlyph = GlyphBox(textBlock, 0, 2, 110f, 20f, -10f, 3f)
        val textLine = line(left, 0, 0f, 300f, 100f, 20f, listOf(textGlyph), textBlock, 0, 2)
        val caretLine = line(caretStream, 0, 140f, 300f, 100f, 20f, emptyList(), b, 0, 0)
        val leftRegion = TextRegion(0f, 300f, 100f, 120f)
        val caretRegion = TextRegion(140f, 300f, 100f, 120f)
        val p = page(
            listOf(m to MediaPlacement(0, 0f, 0f, 100f, 200f)),
            listOf(
                StreamLayoutResult(left, leftRegion, listOf(textLine)),
                StreamLayoutResult(caretStream, caretRegion, listOf(caretLine))
            ),
            listOf(leftRegion, caretRegion)
        )
        val caret = CaretPosition(0, caretStream, b, 0, rowHint = 0)
        // 媒体右缘 100 与光标 140 之间夹着文字字形 110..130 → 不删媒体
        assertNull(MediaCaretDeletionRule.adjacentMedia(p, caret, MediaDeleteDirection.BACKWARD))
    }

    @Test
    fun forwardRuleDeletesMediaRightOfCaretWhenNothingBetween() {
        val m = BlockId("m")
        val b = BlockId("b")
        val left = StreamId("left")
        val g1 = GlyphBox(b, 0, 1, 0f, 10f, -10f, 3f)
        val g2 = GlyphBox(b, 1, 2, 10f, 10f, -10f, 3f)
        val l = line(left, 0, 0f, 145f, 0f, 20f, listOf(g1, g2), b, 0, 2)
        val region = TextRegion(0f, 145f, 0f, 100f)
        val p = page(
            listOf(m to MediaPlacement(0, 150f, 0f, 100f, 100f)),
            listOf(StreamLayoutResult(left, region, listOf(l))),
            listOf(region)
        )
        val caret = CaretPosition(0, left, b, 2, rowHint = 0)
        assertEquals(m, MediaCaretDeletionRule.adjacentMedia(p, caret, MediaDeleteDirection.FORWARD))
    }

    @Test
    fun forwardRuleRejectsWhenTextBetweenCaretAndMedia() {
        val m = BlockId("m")
        val b = BlockId("b")
        val textBlock = BlockId("txt")
        val left = StreamId("left")
        val other = StreamId("other")
        val g = GlyphBox(textBlock, 0, 2, 50f, 20f, -10f, 3f)
        val blockLine = line(left, 0, 0f, 40f, 0f, 20f, emptyList(), b, 0, 0)
        val betweenLine = line(other, 0, 0f, 300f, 0f, 20f, listOf(g), textBlock, 0, 2)
        val region = TextRegion(0f, 300f, 0f, 100f)
        val p = page(
            listOf(m to MediaPlacement(0, 150f, 0f, 100f, 100f)),
            listOf(
                StreamLayoutResult(left, region, listOf(blockLine)),
                StreamLayoutResult(other, region, listOf(betweenLine))
            ),
            listOf(region)
        )
        val caret = CaretPosition(0, left, b, 0, rowHint = 0)
        // 光标 x=0，媒体左缘 150，中间 50..70 有文字 → 不删媒体
        assertNull(MediaCaretDeletionRule.adjacentMedia(p, caret, MediaDeleteDirection.FORWARD))
    }
}
