package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.core.media.MediaInsertionAnchorResolver
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.LayoutContourMode
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.MediaShape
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

/** 新字段可选编解码 + 新几何下媒体插入锚点/光标闭包。 */
class ContourCodecAndInsertionTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
            TextMetrics(10f, -10f, 3f)
    }

    private val cfg = StreamLayoutConfig(
        contentWidth = 300f, baseFontPx = 10f, lineSpacingMultiplier = 1f, lineSpacingExtra = 0f,
        textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f,
        layoutMode = LayoutMode.POLYGON_V2
    )
    private val m = M()

    @Test
    fun contourLineTailInsertionAnchorUsesActualLineSpan() {
        val mId = BlockId("m"); val bId = BlockId("b")
        val article = Article(
            id = "a",
            blocks = mapOf(
                mId to MediaBlock(mId, MediaKind.IMAGE),
                bId to TextBlock(bId, "a".repeat(160))
            ),
            logicalOrder = listOf(mId, bId),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(299f, 1f), listOf(bId))),
            mediaPlacements = mapOf(
                mId to MediaPlacement(
                    0, 50f, 0f, 100f, 100f,
                    shape = MediaShape.CUSTOM, customPolygonPoints = "0,0;1,0;0.2,1",
                    layoutContour = LayoutContourMode.OCCUPANCY_SHAPE
                )
            )
        )
        val page = ArticleLayout.layout(article, 0, cfg, m)
        assertTrue(page.issues.toString(), page.issues.isEmpty())
        val line = page.streams.flatMap { it.lines }.firstOrNull { it.glyphs.isNotEmpty() }
            ?: error("no lines")
        val endPos = CaretPosition(
            pageIndex = 0, streamId = line.streamId, blockId = line.blockId,
            offsetInBlock = line.endOffset, affinity = CaretAffinity.DOWNSTREAM, rowHint = line.rowIndex
        )
        val ctx = MediaInsertionAnchorResolver.resolve(page, endPos, 300f)
        assertNotNull(ctx)
        val anchor = ctx!!.anchor
        assertTrue("锚点行左界不得超出内容", anchor.lineLeft >= 0f)
        assertTrue("锚点可写右缘不能超过内容宽", anchor.regionRight <= 300.01f)
        assertTrue("锚点行右缘 < 可写右缘（短行尾仍有空间）", anchor.lineRight <= anchor.regionRight + 0.01f)
        assertNotNull(anchor.lineSpan)
    }

    @Test
    fun insertAndDeleteMediaInContourModeKeepsTextCoveredAndCaretResolvable() {
        val b0 = BlockId("b0"); val main = StreamId("main")
        val article = Article(
            id = "a",
            blocks = mapOf(b0 to TextBlock(b0, "hello world")),
            logicalOrder = listOf(b0),
            streams = listOf(TextStream(main, 0, StreamAnchor(1f, 1f), listOf(b0))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article, CaretPosition(0, main, b0, 5))
        s.layout(cfg, m)
        val media = MediaBlock(BlockId("m1"), MediaKind.IMAGE, "/tmp/x.png")
        val placement = MediaPlacement(
            0, 60f, 10f, 80f, 60f,
            shape = MediaShape.CUSTOM, customPolygonPoints = "0,0;1,0;0.5,1",
            layoutContour = LayoutContourMode.OCCUPANCY_SHAPE
        )
        assertTrue(s.insertMedia(media, placement, 300f, 7f, 5f))
        val page = s.layout(cfg, m)
        assertNotNull(page.resolveCaret(s.caret!!))
        val lines = page.streams.flatMap { it.lines }
        val all = lines.sortedBy { it.y }.joinToString("") { l -> l.glyphs.joinToString("") { it.from.toString() } }
        assertTrue("有排版行", lines.isNotEmpty())
        assertTrue("插入后仍有文字", s.article.blocks.values.filterIsInstance<TextBlock>().sumOf { it.text.length } == "hello world".length)
        assertTrue(s.deleteMediaBlock(media.id))
        val after = s.layout(cfg, m)
        assertNotNull(after.resolveCaret(s.caret!!))
        assertEquals("hello world", (s.article.blocks[b0] as TextBlock).text)
    }
}
