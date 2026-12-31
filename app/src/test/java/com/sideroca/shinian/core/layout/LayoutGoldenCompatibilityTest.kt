package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 阶段 0 golden：默认 LEGACY_RECT 逐行逐坐标不变；
 * 新几何在纯矩形区域上退化为与旧实现相同的结果。
 */
class LayoutGoldenCompatibilityTest {
    private class FixedMeasurer : TextMeasurer {
        override fun base(fontSizePx: Float): TextMetrics =
            TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)

        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle): TextMetrics =
            TextMetrics(fontSizePx, -fontSizePx, fontSizePx * 0.3f)
    }

    private val cfg = StreamLayoutConfig(
        contentWidth = 300f, baseFontPx = 10f, lineSpacingMultiplier = 1f, lineSpacingExtra = 0f,
        textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f
    )
    private val measurer = FixedMeasurer()

    private fun middleMediaArticle(): Article {
        val m = BlockId("m"); val l = BlockId("l"); val r = BlockId("r")
        return Article(
            id = "golden",
            blocks = mapOf(
                m to MediaBlock(m, MediaKind.IMAGE),
                l to TextBlock(l, "L".repeat(20)),
                r to TextBlock(r, "RRRRR")
            ),
            logicalOrder = listOf(l, m, r),
            streams = listOf(
                TextStream(StreamId("left"), 0, StreamAnchor(1f, 1f), listOf(l)),
                TextStream(StreamId("right"), 0, StreamAnchor(299f, 1f), listOf(r))
            ),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 0f, 100f, 80f))
        )
    }

    @Test
    fun legacyRegionsAndLinesMatchGoldenSnapshot() {
        val page = ArticleLayout.layout(middleMediaArticle(), 0, cfg, measurer)
        val regions = page.regions.map { listOf(it.x0, it.x1, it.y0, it.y1, it.caretOnly) }
        assertEquals(
            listOf(
                listOf(0f, 95f, 0f, 80f, false),
                listOf(205f, 300f, 0f, 80f, false),
                listOf(0f, 300f, 80f, Float.MAX_VALUE, false)
            ),
            regions
        )

        val left = page.stream(StreamId("left"))!!
        assertEquals(3, left.lines.size)
        assertEquals(listOf(0f, 13f, 26f), left.lines.map { it.y })
        assertEquals(listOf(13f, 13f, 13f), left.lines.map { it.height })
        assertEquals(listOf(0f, 0f, 0f), left.lines.map { it.x0 })
        assertEquals(listOf(95f, 95f, 95f), left.lines.map { it.x1 })
        assertEquals(listOf(9, 9, 2), left.lines.map { it.glyphs.size })
        assertEquals(0, left.lines[0].startOffset)
        assertEquals(9, left.lines[0].endOffset)
        assertEquals(20, left.lines[2].endOffset)
        assertEquals(listOf(0f, 10f, 20f), left.lines[0].glyphs.take(3).map { it.x })

        val right = page.stream(StreamId("right"))!!
        assertEquals(1, right.lines.size)
        assertEquals(0f, right.lines[0].y)
        assertEquals(205f, right.lines[0].x0)
        assertEquals(300f, right.lines[0].x1)
        assertEquals(5, right.lines[0].glyphs.size)

        val click = page.caretForClick(24f, 5f)!!
        assertEquals(2, click.offsetInBlock)
        assertEquals(0, click.rowHint)
        val geo = page.resolveCaret(click)!!
        assertEquals(20f, geo.x, 0.01f)
        assertNotNull(page.caretForClick(36f, 5f))
        assertEquals(4, page.caretForClick(36f, 5f)!!.offsetInBlock)
    }

    @Test
    fun geometryPathOnRectRegionEqualsLegacyLineByLine() {
        val b = BlockId("b")
        val article = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, "a".repeat(20))),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val region = TextRegion(0f, 95f, 0f, 80f)
        val fragments = ArticleLayout.paragraphFragments(article.blocks[b] as TextBlock)
        val legacy = StreamLayoutEngine.layout(
            article, StreamId("main"), region, fragments, null,
            cfg.copy(layoutMode = LayoutMode.LEGACY_RECT), measurer
        )
        val geometry = StreamLayoutEngine.layout(
            article, StreamId("main"), region, fragments, null,
            cfg.copy(layoutMode = LayoutMode.POLYGON_V2), measurer
        )
        assertEquals(legacy.lines.size, geometry.lines.size)
        for (i in legacy.lines.indices) {
            val a = legacy.lines[i]
            val bLine = geometry.lines[i]
            assertEquals(a.y, bLine.y, 0f)
            assertEquals(a.height, bLine.height, 0f)
            assertEquals(a.baseline, bLine.baseline, 0f)
            assertEquals(a.x0, bLine.x0, 0f)
            assertEquals(a.x1, bLine.x1, 0f)
            assertEquals(a.startOffset, bLine.startOffset)
            assertEquals(a.endOffset, bLine.endOffset)
            assertEquals(a.glyphs.map { Triple(it.from, it.to, it.x) },
                bLine.glyphs.map { Triple(it.from, it.to, it.x) })
        }
    }

    @Test
    fun rotatedMediaLayoutUsesUnrotatedOccupancyBox() {
        val b = BlockId("b"); val m = BlockId("m")
        val article = Article(
            id = "rot",
            blocks = mapOf(b to TextBlock(b, "hello"), m to MediaBlock(m, MediaKind.VIDEO)),
            logicalOrder = listOf(b, m),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(299f, 50f), listOf(b))),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 40f, 100f, 40f, rotationDeg = 90f))
        )
        val page = ArticleLayout.layout(article, 0, cfg, measurer)
        val main = page.stream(StreamId("main"))!!
        // 旋转不撑大布局框：右区仍从未旋转占位框右缘 200 + gap 5 = 205 开始。
        assertEquals(205f, main.region.x0, 0.01f)
        assertEquals(300f, main.region.x1, 0.01f)
        assertEquals(205f, main.lines[0].x0, 0.01f)
        assertEquals(300f, main.lines[0].x1, 0.01f)
    }
}
