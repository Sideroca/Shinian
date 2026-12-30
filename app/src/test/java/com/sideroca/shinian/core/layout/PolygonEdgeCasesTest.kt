package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.LayoutContourMode
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.InlineObject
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
import kotlin.math.cos
import kotlin.math.sin

/** 轮廓边界：POLYGON_V1/V2、非法/NaN/Inf/超限回退、洞、本地点、空/极端输入。 */
class PolygonEdgeCasesTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
            TextMetrics(10f, -fontSizePx, fontSizePx * 0.3f)
    }

    private val m = M()
    private val baseCfg = StreamLayoutConfig(
        contentWidth = 300f, baseFontPx = 10f,
        lineSpacingMultiplier = 1f, lineSpacingExtra = 0f,
        textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f
    )

    private fun cfg(mode: LayoutMode) = baseCfg.copy(layoutMode = mode)

    private fun article(
        text: String = "a".repeat(140),
        placement: MediaPlacement
    ): Article {
        val mId = BlockId("m"); val b = BlockId("b")
        return Article(
            id = "a",
            blocks = mapOf(mId to MediaBlock(mId, MediaKind.IMAGE), b to TextBlock(b, text)),
            logicalOrder = listOf(mId, b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(299f, 1f), listOf(b))),
            mediaPlacements = mapOf(mId to placement)
        )
    }

    private fun assertCovered(a: Article, page: PageLayoutResult) {
        for ((id, blk) in a.blocks) {
            if (blk !is TextBlock) continue
            val len = blk.text.length
            if (len == 0) continue
            val ivs = page.streams.flatMap { it.lines }
                .filter { it.blockId == id && it.endOffset > it.startOffset }
                .map { it.startOffset.coerceIn(0, len) to it.endOffset.coerceIn(0, len) }
            for (i in 0 until len) {
                if (blk.text[i] == '\n' || blk.text[i] == '\r') continue
                assertTrue("文字未覆盖 idx=$i", ivs.any { i >= it.first && i < it.second })
            }
        }
    }

    private fun dump(page: PageLayoutResult): String = page.streams.joinToString("|") { st ->
        val r = st.region
        "${st.streamId.value}:${r.x0},${r.x1},${r.y0},${r.y1}=" +
            st.lines.joinToString(";") { l ->
                "${l.y},${l.height},${l.x0},${l.x1},${l.startOffset}-${l.endOffset}:" +
                    l.glyphs.joinToString(",") { "${it.from}@${it.x}" }
            }
    }

    @Test
    fun bothPolygonModesWrapSlantedContourLineByLine() {
        for (mode in listOf(LayoutMode.POLYGON_V1, LayoutMode.POLYGON_V2)) {
            val pl = MediaPlacement(
                0, 50f, 0f, 100f, 100f,
                shape = MediaShape.CUSTOM,
                customPolygonPoints = "0,0;1,0;0.2,1",
                layoutContour = LayoutContourMode.OCCUPANCY_SHAPE
            )
            val a = article(placement = pl)
            val page = ArticleLayout.layout(a, 0, cfg(mode), m)
            assertTrue("mode=$mode issues=${page.issues}", page.issues.isEmpty())
            assertCovered(a, page)
            val lines = page.streams.flatMap { it.lines }.filter { it.glyphs.isNotEmpty() }
            assertTrue("mode=$mode 应有多行", lines.size >= 2)
            val xs = lines.map { it.x0 }.distinct().sorted()
            assertTrue("mode=$mode 斜边每行左界应变化: $xs", xs.size >= 2)
            assertTrue(lines.all { it.x0 >= -0.01f && it.x1 <= 300.01f })
        }
    }

    @Test
    fun invalidPolygonsSafelyFallbackToOccupancyRectForBothModes() {
        val huge = (0 until 5000).joinToString(";") { i ->
            val a = 2.0 * Math.PI * i / 5000
            "${0.5 + 0.4 * cos(a)},${0.5 + 0.4 * sin(a)}"
        }
        val variants = listOf(
            "",
            "0,0",
            "0,0;1,1",
            "0,0;1,0;NaN,1",
            "0,0;1,0;Infinity,1",
            "0,0;0,0;0,0",
            "0,0;1,0;1,0;0,0",
            "0,0;1,0;1,1;0,1;0,0;0,0;0,0", // 重复点/退化但可能仍有面积：只要求不崩且文本覆盖
            huge
        )
        for (mode in listOf(LayoutMode.POLYGON_V1, LayoutMode.POLYGON_V2)) {
            for ((idx, raw) in variants.withIndex()) {
                val shape = MediaPlacement(
                    0, 100f, 10f, 100f, 80f,
                    shape = MediaShape.CUSTOM,
                    customPolygonPoints = raw,
                    layoutContour = LayoutContourMode.OCCUPANCY_SHAPE
                )
                val rect = shape.copy(layoutContour = LayoutContourMode.OCCUPANCY_RECT)
                val a = article(placement = shape)
                val page = ArticleLayout.layout(a, 0, cfg(mode), m)
                assertCovered(a, page)
                // 明确非法/超限的前几项必须与占位矩形逐值一致。
                if (idx <= 6 || idx == variants.lastIndex) {
                    val pRect = ArticleLayout.layout(article(placement = rect), 0, cfg(mode), m)
                    assertEquals(
                        "mode=$mode variant=$idx 应回退占位矩形",
                        dump(pRect), dump(page)
                    )
                }
            }
        }
    }

    @Test
    fun pathOnlyCustomAndNonFiniteShapeFallBackToRect() {
        val pathOnly = MediaPlacement(
            0, 80f, 10f, 100f, 80f,
            shape = MediaShape.CUSTOM,
            customShapePath = "M0 0 L100 0 L50 60 Z",
            customPolygonPoints = "",
            layoutContour = LayoutContourMode.OCCUPANCY_SHAPE
        )
        val rect = pathOnly.copy(layoutContour = LayoutContourMode.OCCUPANCY_RECT)
        val page = ArticleLayout.layout(article(placement = pathOnly), 0, cfg(LayoutMode.POLYGON_V2), m)
        val pageRect = ArticleLayout.layout(article(placement = rect), 0, cfg(LayoutMode.POLYGON_V2), m)
        assertEquals(dump(pageRect), dump(page))
    }

    @Test
    fun localPixelPolygonIsNormalizedWithinDisplayBox() {
        val pl = MediaPlacement(
            0, 50f, 20f, 100f, 60f,
            shape = MediaShape.CUSTOM,
            customPolygonPoints = "0,0;100,0;50,60",
            layoutContour = LayoutContourMode.OCCUPANCY_SHAPE
        )
        val outline = MediaOutlines.fromPlacement(pl, 300f)
        assertNotNull(outline)
        val b = outline!!.bounds
        assertEquals(50f, b.x0, 0.01f)
        assertEquals(150f, b.x1, 0.01f)
        assertEquals(20f, b.y0, 0.01f)
        assertEquals(80f, b.y1, 0.01f)
    }

    @Test
    fun holeOutlineProducesWritableRegionThroughHoleBand() {
        val outer = PolyRing(listOf(
            Point2(0f, 0f), Point2(100f, 0f), Point2(100f, 100f), Point2(0f, 100f)
        ))
        val hole = PolyRing(listOf(
            Point2(25f, 25f), Point2(75f, 25f), Point2(75f, 75f), Point2(25f, 75f)
        ))
        val outline = MediaOutline(
            BlockId("m"), listOf(outer, hole),
            RegionBounds(0f, 100f, 0f, 100f)
        )
        val regions = ContourRegions.compute(
            outlines = listOf(outline),
            contentWidth = 100f,
            minTextWidth = 7f,
            pad = 0f,
            verticalPad = 0f
        )
        val spansAt50 = regions.flatMap { r -> r.geometry.spansAt(50f).map { r.key to it } }
        assertTrue(
            "洞 y=50 应出现可写区间 [25,75]，实际=$spansAt50",
            spansAt50.any { (_, sp) -> sp.x0 <= 25.01f && sp.x1 >= 74.99f }
        )
    }


    @Test
    fun multipleInlineObjectsAndEmptyParagraphsWorkInBothPolygonModes() {
        val b = BlockId("b"); val mId = BlockId("m")
        val ph = '\uE004'
        val block = TextBlock(
            id = b,
            text = "ab${ph}cd$ph\n\n${ph}end",
            objects = listOf(
                InlineObject(BlockId("o1"), 2, 3, 30f, -12f, 3f, "fold", mapOf("title" to "折1")),
                InlineObject(BlockId("o2"), 5, 6, 18f, -16f, 4f, "math", mapOf("latex" to "x^2")),
                InlineObject(BlockId("o3"), 9, 10, 24f, -10f, 3f, "audio", mapOf("title" to "音"))
            )
        )
        val article = Article(
            id = "multiobj",
            blocks = mapOf(b to block, mId to MediaBlock(mId, MediaKind.IMAGE)),
            logicalOrder = listOf(mId, b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = mapOf(
                mId to MediaPlacement(
                    0, 120f, 10f, 80f, 70f,
                    shape = MediaShape.CUSTOM,
                    customPolygonPoints = "0,0;1,0;0.4,1",
                    layoutContour = LayoutContourMode.OCCUPANCY_SHAPE
                )
            )
        )
        var v1Dump: String? = null
        for (mode in listOf(LayoutMode.POLYGON_V1, LayoutMode.POLYGON_V2)) {
            val page = ArticleLayout.layout(article, 0, cfg(mode), m)
            assertCovered(article, page)
            val glyphObjects = page.streams.flatMap { it.lines }.flatMap { it.glyphs }
                .mapNotNull { it.inlineObjectId }.toSet()
            assertEquals(setOf(BlockId("o1"), BlockId("o2"), BlockId("o3")), glyphObjects)
            val d = dump(page)
            if (v1Dump == null) v1Dump = d else assertEquals("V1/V2 当前应同构", v1Dump, d)
        }
    }

    @Test
    fun emptyArticleAndExtremeInvalidMediaDoNotCrashOrLoseText() {
        // 空文章（无 block/stream/media）
        val empty = Article("empty", "", emptyMap(), emptyList(), emptyList(), emptyMap())
        val p = ArticleLayout.layout(empty, 0, cfg(LayoutMode.POLYGON_V2), m)
        assertTrue(p.regions.isNotEmpty())
        assertTrue(p.issues.isEmpty())

        val text = "x".repeat(120)
        val cases = listOf(
            MediaPlacement(0, Float.NaN, 0f, 50f, 50f),
            MediaPlacement(0, 10f, Float.POSITIVE_INFINITY, 50f, 50f),
            MediaPlacement(0, 10f, 10f, 0f, 0f),
            MediaPlacement(0, 10f, 10f, -20f, -30f)
        )
        for ((idx, pl) in cases.withIndex()) {
            val a = article(text, pl)
            val page = ArticleLayout.layout(a, 0, cfg(LayoutMode.POLYGON_V2), m)
            assertCovered(a, page)
            // 任何行坐标都不能是 NaN/Inf。
            for (st in page.streams) for (l in st.lines) {
                assertFalse("case=$idx line.y NaN", l.y.isNaN() || l.y.isInfinite())
                assertFalse("case=$idx line.height NaN", l.height.isNaN() || l.height.isInfinite())
                assertTrue("case=$idx line height >= 1", l.height >= 1f)
            }
        }
    }
}
