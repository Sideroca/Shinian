package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.InlineObject
import com.sideroca.shinian.core.model.LayoutContourMode
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.MediaShape
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextSpan
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** 固定 seed 边界 fuzz：空/超长文本、多对象、随机多边形/字号/行距、新旧模式几何有限性。 */
class LayoutEdgeFuzzTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
            TextMetrics(10f, -fontSizePx, fontSizePx * 0.3f)
    }

    private val m = M()

    private fun randomPolygon(rnd: Random): String {
        val n = rnd.nextInt(0, 12) // 包含 0..2 点非法值
        if (n == 0) return ""
        return (0 until n).joinToString(";") { i ->
            val a = 2 * Math.PI * i / n
            val r = 0.15f + rnd.nextFloat() * 0.4f
            val x = 0.5f + cos(a).toFloat() * r
            val y = 0.5f + sin(a).toFloat() * r
            "${x},${y}"
        }
    }

    @Test
    fun randomArticlesAcrossLegacyAndPolygonModesHaveFiniteGeometryAndCoverText() {
        for (seed in 1..20) {
            val rnd = Random(seed * 104729 + 7)
            val cw = 40f + rnd.nextInt(0, 300)
            val baseFont = 8f + rnd.nextInt(0, 12)
            val cfgBase = StreamLayoutConfig(
                contentWidth = cw, baseFontPx = baseFont,
                lineSpacingMultiplier = 0.8f + rnd.nextInt(0, 8) / 10f,
                lineSpacingExtra = rnd.nextInt(0, 4).toFloat(),
                textMediaGapPx = rnd.nextInt(0, 8).toFloat(),
                minTextWidth = 4f + rnd.nextInt(0, 8),
                mediaVerticalPad = rnd.nextInt(0, 5).toFloat()
            )
            val blocks = LinkedHashMap<BlockId, com.sideroca.shinian.core.model.ContentBlock>()
            val order = ArrayList<BlockId>()
            val mediaIds = ArrayList<BlockId>()
            val streamIds = ArrayList<StreamId>()

            val textLen = if (seed % 7 == 0) 0 else rnd.nextInt(0, 600)
            val b = BlockId("b")
            val sb = StringBuilder()
            for (i in 0 until textLen) {
                sb.append(if (i > 0 && i % 29 == 0) '\n' else ('a' + (i % 5)))
            }
            val spans = ArrayList<TextSpan>()
            if (textLen > 0) {
                val s = rnd.nextInt(0, textLen)
                val e = rnd.nextInt(s, textLen + 1)
                if (e > s) spans.add(TextSpan(s, e, TextStyle(fontScale = 0.5f + rnd.nextInt(0, 20) / 10f)))
            }
            val objects = ArrayList<InlineObject>()
            if (textLen >= 4 && rnd.nextBoolean()) {
                objects.add(
                    InlineObject(BlockId("o"), 1, 2, width = 10f + rnd.nextInt(0, 30),
                        ascent = -baseFont, descent = baseFont * 0.3f, kind = "fold")
                )
            }
            blocks[b] = TextBlock(b, sb.toString(), spans, objects)
            order.add(b)

            val mediaCount = rnd.nextInt(0, 4)
            for (i in 0 until mediaCount) {
                val mid = BlockId("m$i")
                blocks[mid] = MediaBlock(mid, if (rnd.nextBoolean()) MediaKind.IMAGE else MediaKind.VIDEO)
                order.add(mid)
                mediaIds.add(mid)
            }
            streamIds.add(StreamId("s0"))
            // 可有多条文字流引用同一块？不合法；仅一条主流 + 空合成流由排版生成。
            val placements = LinkedHashMap<BlockId, MediaPlacement>()
            for ((i, mid) in mediaIds.withIndex()) {
                val shapes = listOf(MediaShape.RECT, MediaShape.ROUND, MediaShape.CIRCLE, MediaShape.CUSTOM)
                val shape = shapes[rnd.nextInt(shapes.size)]
                val raw = if (rnd.nextInt(5) == 0) randomPolygon(Random(seed * 31 + i)) else
                    "0,0;1,0;0.7,0.4;0.3,1"
                placements[mid] = MediaPlacement(
                    pageIndex = 0,
                    x = rnd.nextInt(-20, cw.toInt().coerceAtLeast(20)).toFloat(),
                    y = rnd.nextInt(0, 300).toFloat(),
                    width = 10f + rnd.nextInt(0, 140),
                    height = 10f + rnd.nextInt(0, 120),
                    shape = shape,
                    rotationDeg = rnd.nextInt(-4, 9) * 45f,
                    customPolygonPoints = raw,
                    layoutContour = if (rnd.nextBoolean()) LayoutContourMode.OCCUPANCY_SHAPE else LayoutContourMode.OCCUPANCY_RECT
                )
            }
            val article = Article(
                id = "f$seed",
                blocks = blocks,
                logicalOrder = order,
                streams = listOf(TextStream(streamIds[0], 0, StreamAnchor(1f, 1f), listOf(b))),
                mediaPlacements = placements
            )
            for (mode in listOf(LayoutMode.LEGACY_RECT, LayoutMode.POLYGON_V1, LayoutMode.POLYGON_V2)) {
                val cfg = cfgBase.copy(layoutMode = mode)
                val page = try {
                    ArticleLayout.layout(article, 0, cfg, m)
                } catch (t: Throwable) {
                    fail("seed=$seed mode=$mode 布局抛异常：${t.message}\narticle=$article")
                    return
                }
                for (st in page.streams) for (l in st.lines) {
                    assertTrue(
                        "seed=$seed mode=$mode 非法行坐标 y=${l.y} h=${l.height} x0=${l.x0} x1=${l.x1}",
                        l.y.isFinite() && l.height.isFinite() && l.height >= 1f &&
                            l.x0.isFinite() && l.x1.isFinite() && l.x1 >= l.x0 - 0.01f
                    )
                    for (g in l.glyphs) {
                        assertTrue(
                            "seed=$seed mode=$mode 非法 glyph x=${g.x} w=${g.width}",
                            g.x.isFinite() && g.width.isFinite() && g.width >= 0f
                        )
                    }
                }
                // 非换行字符必须全部被行覆盖（文字不丢）
                for ((id, blk) in article.blocks) {
                    if (blk !is TextBlock) continue
                    val len = blk.text.length
                    if (len == 0) continue
                    val ivs = page.streams.flatMap { it.lines }
                        .filter { it.blockId == id && it.endOffset > it.startOffset }
                        .map { it.startOffset.coerceIn(0, len) to it.endOffset.coerceIn(0, len) }
                    for (i in 0 until len) {
                        if (blk.text[i] == '\n' || blk.text[i] == '\r') continue
                        assertTrue(
                            "seed=$seed mode=$mode 文字未覆盖 $i",
                            ivs.any { i >= it.first && i < it.second }
                        )
                    }
                }
                // 采样点 hit 不抛异常、坐标有限
                for (pt in listOf(0f to 0f, cw / 2f to 5f, cw to 20f, 1f to 400f)) {
                    val hit = page.hitTest(pt.first, pt.second)
                    if (hit is PageHit.Caret) {
                        val p = hit.position
                        assertTrue(p.virtualY == null || p.virtualY.isFinite())
                    }
                }
            }
        }
    }

    @Test
    fun veryLongTextWithContourKeepsAllCharactersCoveredAndFinite() {
        val mId = BlockId("m"); val b = BlockId("b")
        val text = buildString {
            for (i in 0 until 30000) append(if (i > 0 && i % 137 == 0) '\n' else ('a' + (i % 26)))
        }
        val article = Article(
            id = "long",
            blocks = mapOf(
                mId to MediaBlock(mId, MediaKind.IMAGE),
                b to TextBlock(b, text)
            ),
            logicalOrder = listOf(mId, b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = mapOf(
                mId to MediaPlacement(
                    0, 80f, 100f, 120f, 160f,
                    shape = MediaShape.CUSTOM,
                    customPolygonPoints = "0,0;1,0;0.8,0.5;0.3,1;0,0.6",
                    layoutContour = LayoutContourMode.OCCUPANCY_SHAPE
                )
            )
        )
        val cfg = StreamLayoutConfig(
            contentWidth = 320f, baseFontPx = 10f,
            lineSpacingMultiplier = 1.05f, lineSpacingExtra = 0.5f,
            textMediaGapPx = 4f, minTextWidth = 7f, mediaVerticalPad = 0f,
            layoutMode = LayoutMode.POLYGON_V2
        )
        val page = ArticleLayout.layout(article, 0, cfg, m)
        val ivs = page.streams.flatMap { it.lines }
            .filter { it.blockId == b && it.endOffset > it.startOffset }
            .map { it.startOffset.coerceIn(0, text.length) to it.endOffset.coerceIn(0, text.length) }
        for (i in text.indices) {
            if (text[i] == '\n') continue
            assertTrue("长文第 $i 字未覆盖", ivs.any { i >= it.first && i < it.second })
        }
        assertTrue(page.streams.sumOf { it.lines.size } > 100)
        for (st in page.streams) for (l in st.lines) {
            assertTrue(l.y.isFinite() && l.height.isFinite() && l.height >= 1f && l.x1 >= l.x0 - 0.01f)
        }
    }
}
