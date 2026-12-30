package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.media.MediaInsertionAnchorResolver
import com.sideroca.shinian.core.media.MediaPlacementSolver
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 媒体插入求解器在轮廓 span / 短行 / 虚拟光标 / 下方列限制下的行为。 */
class MediaInsertionContourEdgeTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
            TextMetrics(10f, -fontSizePx, fontSizePx * 0.3f)
    }

    private val m = M()
    private val cfg = StreamLayoutConfig(
        contentWidth = 300f, baseFontPx = 10f,
        lineSpacingMultiplier = 1f, lineSpacingExtra = 0f,
        textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f,
        layoutMode = LayoutMode.POLYGON_V2
    )

    private fun slantArticle(): Article {
        val mId = BlockId("m"); val b = BlockId("b")
        return Article(
            id = "a",
            blocks = mapOf(
                mId to MediaBlock(mId, MediaKind.IMAGE),
                b to TextBlock(b, "a".repeat(200))
            ),
            logicalOrder = listOf(mId, b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = mapOf(
                mId to MediaPlacement(
                    0, 150f, 0f, 100f, 100f,
                    shape = MediaShape.CUSTOM,
                    customPolygonPoints = "0,0;1,0;1,1;0.2,1",
                    layoutContour = LayoutContourMode.OCCUPANCY_SHAPE
                )
            )
        )
    }

    @Test
    fun contourLineInsertionUsesActualSpanAndNeverExceedsIt() {
        val page = ArticleLayout.layout(slantArticle(), 0, cfg, m)
        assertTrue(page.issues.toString(), page.issues.isEmpty())
        val anchors = ArrayList<com.sideroca.shinian.core.media.MediaInsertionAnchor>()
        for (line in page.streams.flatMap { it.lines }.filter { it.glyphs.isNotEmpty() }) {
            val pos = CaretPosition(
                pageIndex = 0, streamId = line.streamId, blockId = line.blockId,
                offsetInBlock = line.endOffset, affinity = CaretAffinity.DOWNSTREAM, rowHint = line.rowIndex
            )
            val ctx = MediaInsertionAnchorResolver.resolve(page, pos, 300f) ?: continue
            val a = ctx.anchor
            assertNotNull("锚点应带 lineSpan", a.lineSpan)
            assertTrue("可写右缘不超内容宽", a.regionRight <= 300.01f)
            assertTrue("行右缘 <= 可写右缘", a.lineRight <= a.regionRight + 0.01f)
            anchors.add(a)
            // 实际求解不能超出可写 span 右缘（推挤特例除外；行尾不是两字之间）。
            val r = MediaPlacementSolver.fitOnLine(
                a, naturalWidth = 120f, naturalHeight = 60f,
                contentWidth = 300f, gap = 5f, minWidth = 1f, minHeight = 1f
            )
            if (r is MediaPlacementSolver.Result.Placed) {
                assertTrue("媒体 x=${r.x} w=${r.width} 超出 spanRight=${a.regionRight}", r.x + r.width <= a.regionRight + 0.01f)
                assertTrue(r.x >= a.lineLeft - 0.01f)
                assertTrue(r.y >= a.lineTop - 0.01f)
            }
        }
        assertTrue("应采样到多处锚点", anchors.size >= 2)
        assertTrue("斜边不同 y 的可用右缘应变化", anchors.map { it.regionRight }.distinct().size >= 2)
    }

    @Test
    fun virtualCaretInEmptyContourRegionResolvesSpanAndSolves() {
        val l = BlockId("l"); val mId = BlockId("m")
        val article = Article(
            id = "a",
            blocks = mapOf(
                l to TextBlock(l, "left"),
                mId to MediaBlock(mId, MediaKind.IMAGE)
            ),
            logicalOrder = listOf(l, mId),
            streams = listOf(TextStream(StreamId("left"), 0, StreamAnchor(1f, 1f), listOf(l))),
            mediaPlacements = mapOf(
                mId to MediaPlacement(
                    0, 100f, 0f, 100f, 80f,
                    shape = MediaShape.CUSTOM,
                    customPolygonPoints = "0,0;1,0;1,1;0,1",
                    layoutContour = LayoutContourMode.OCCUPANCY_SHAPE
                )
            )
        )
        val page = ArticleLayout.layout(article, 0, cfg, m)
        val rightEmpty = page.streams.firstOrNull { it.lines.isEmpty() && it.region.x0 >= 200f }
            ?: error("no empty right contour region")
        val fakeCaret = CaretPosition(
            pageIndex = 0, streamId = rightEmpty.streamId, blockId = null,
            offsetInBlock = 0, affinity = CaretAffinity.DOWNSTREAM,
            virtualY = 10f, virtualRowIndex = 0
        )
        val ctx = MediaInsertionAnchorResolver.resolve(page, fakeCaret, 300f)
        assertNotNull(ctx)
        val a = ctx!!.anchor
        assertNotNull(a.lineSpan)
        assertTrue(a.lineLeft >= 204f)
        assertTrue(a.regionRight >= a.lineLeft)
        assertFalse("右区下方没有其他列文字", a.hasTextBelow)
        val solved = MediaPlacementSolver.solve(ctx, 80f, 40f, 300f, 5f, 1f, 1f)
        assertNotNull(solved)
        assertTrue(solved!!.x >= a.lineLeft - 0.01f)
        assertTrue(solved.x + solved.width <= a.regionRight + 0.01f)
        // 没有光标 → 拒绝插入
        assertNull(MediaInsertionAnchorResolver.resolve(page, null, 300f))
    }

    @Test
    fun contourRightColumnInsertionDoesNotTreatOtherColumnTextAsTextBelow() {
        // 只有左列有文字，右列空：右列空虚拟插入点 hasTextBelow 应为 false（不能扫到左列）。
        val l = BlockId("l"); val mId = BlockId("m")
        val article = Article(
            id = "a",
            blocks = mapOf(
                l to TextBlock(l, "x".repeat(20)),
                mId to MediaBlock(mId, MediaKind.IMAGE)
            ),
            logicalOrder = listOf(l, mId),
            streams = listOf(TextStream(StreamId("left"), 0, StreamAnchor(1f, 1f), listOf(l))),
            mediaPlacements = mapOf(
                mId to MediaPlacement(
                    0, 100f, 0f, 100f, 80f,
                    shape = MediaShape.CUSTOM,
                    customPolygonPoints = "0,0;1,0;1,1;0,1",
                    layoutContour = LayoutContourMode.OCCUPANCY_SHAPE
                )
            )
        )
        val page = ArticleLayout.layout(article, 0, cfg, m)
        val rightEmpty = page.streams.firstOrNull { it.lines.isEmpty() && it.region.x0 >= 200f }
            ?: error("no right empty region")
        val caret = CaretPosition(
            0, rightEmpty.streamId, null, 0, CaretAffinity.DOWNSTREAM,
            virtualY = 5f, virtualRowIndex = 0
        )
        val ctx = MediaInsertionAnchorResolver.resolve(page, caret, 300f)
        assertNotNull(ctx)
        assertFalse("左列文字不能算右列文本下方文字", ctx!!.anchor.hasTextBelow)
    }
}
