package com.sideroca.shinian.core.layout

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
import com.sideroca.shinian.core.model.TextSpan
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** 阶段 4：固定种子随机多边形/旋转/字号 + 排版不变量/性能冒烟。 */
class IrregularLayoutFuzzTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
            TextMetrics(10f, -fontSizePx, fontSizePx * 0.3f)
    }

    private val measurer = M()

    private fun randomPolygon(rnd: Random): String {
        val n = rnd.nextInt(3, 9)
        val pts = ArrayList<Pair<Float, Float>>()
        val cx = 0.5f
        val cy = 0.5f
        for (i in 0 until n) {
            val a = (Math.PI * 2 * i / n) + rnd.nextFloat() * 0.3f
            val r = 0.2f + rnd.nextFloat() * 0.32f
            val x = (cx + cos(a).toFloat() * r).coerceIn(0.02f, 0.98f)
            val y = (cy + sin(a).toFloat() * r).coerceIn(0.02f, 0.98f)
            pts.add(x to y)
        }
        return pts.joinToString(";") { "${it.first},${it.second}" }
    }

    private fun randomArticle(seed: Int): Article {
        val rnd = Random(seed * 7919 + 17)
        val m = BlockId("m"); val b = BlockId("b")
        val text = buildString {
            for (i in 0 until 120) append(if (i % 11 == 0) "\n" else ('a' + (i % 7)))
        }
        val fs = 0.8f + rnd.nextFloat() * 1.4f
        val pl = MediaPlacement(
            pageIndex = 0,
            x = 40f + rnd.nextFloat() * 120f,
            y = 10f + rnd.nextFloat() * 100f,
            width = 40f + rnd.nextFloat() * 100f,
            height = 40f + rnd.nextFloat() * 120f,
            shape = MediaShape.CUSTOM,
            rotationDeg = rnd.nextFloat() * 360f - 180f,
            customPolygonPoints = randomPolygon(rnd),
            layoutContour = LayoutContourMode.OCCUPANCY_SHAPE
        )
        return Article(
            id = "f$seed",
            blocks = mapOf(
                m to MediaBlock(m, MediaKind.IMAGE),
                b to TextBlock(b, text, spans = listOf(TextSpan(0, text.length, TextStyle(fontScale = fs))))
            ),
            logicalOrder = listOf(m, b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = mapOf(m to pl)
        )
    }

    @Test
    fun randomPolygonsKeepTextCoveredAndDoNotOverlapContours() {
        val cfg = StreamLayoutConfig(
            contentWidth = 300f, baseFontPx = 10f,
            lineSpacingMultiplier = 1.07f, lineSpacingExtra = 0.3f,
            textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f,
            layoutMode = LayoutMode.POLYGON_V2
        )
        for (seed in 1..30) {
            val article = randomArticle(seed)
            val page = ArticleLayout.layout(article, 0, cfg, measurer)
            // 文字守恒（所有非换行字符都必须被某行覆盖）。
            for ((id, blk) in article.blocks) {
                if (blk !is TextBlock) continue
                val len = blk.text.length
                val ivs = page.streams.flatMap { it.lines }
                    .filter { it.blockId == id && it.endOffset > it.startOffset }
                    .map { it.startOffset.coerceIn(0, len) to it.endOffset.coerceIn(0, len) }
                for (i in 0 until len) {
                    if (blk.text[i] == '\n' || blk.text[i] == '\r') continue
                    assertTrue("seed=$seed 字 $i 未覆盖", ivs.any { i >= it.first && i < it.second })
                }
            }
            val outlines = article.mediaPlacements.mapNotNull { (bid, pl) ->
                MediaOutlines.fromPlacement(pl, cfg.contentWidth)?.copy(blockId = bid)
            }
            // 所有行盒/字形不能压进轮廓内部（轮廓外扩 gap 后仍应留白）。
            for (st in page.streams) for (line in st.lines) {
                assertTrue("seed=$seed 行宽非法 ${line.x0}..${line.x1}", line.x1 >= line.x0 - 0.01f)
                for (g in line.glyphs) {
                    val gx0 = g.x + 1f
                    val gx1 = g.x + g.width - 1f
                    if (gx1 <= gx0) continue
                    for (o in outlines) {
                        for (y in listOf(line.y + 0.5f, (line.y + line.bottom) / 2f, line.bottom - 0.5f)) {
                            for (occ in o.scanlineSpans(y)) {
                                val overlap = minOf(gx1, occ.x1) - maxOf(gx0, occ.x0)
                                assertFalse(
                                    "seed=$seed 字形压轮廓 y=$y gx=$gx0..$gx1 occ=$occ lineY=${line.y}",
                                    overlap > 1f
                                )
                            }
                        }
                    }
                }
            }
            // 采样光标：任意行内位置能解析。
            val lines = page.streams.flatMap { it.lines }.filter { it.glyphs.isNotEmpty() }
            if (lines.isNotEmpty()) {
                val line = lines[seed % lines.size]
                val pos = CaretPosition(
                    pageIndex = 0,
                    streamId = line.streamId,
                    blockId = line.blockId,
                    offsetInBlock = line.startOffset,
                    rowHint = line.rowIndex
                )
                assertTrue("seed=$seed 光标无法解析", page.resolveCaret(pos) != null)
            }
        }
    }

    @Test
    fun largePolygonLayoutCompletesWithinGenerousBudget() {
        // 64 边粗近似圆 + 长文本性能冒烟（只防明显退化，不做精确计时断言）。
        val n = 64
        val pts = (0 until n).joinToString(";") { i ->
            val a = Math.PI * 2 * i / n
            "${0.5f + 0.45f * cos(a).toFloat()},${0.5f + 0.45f * sin(a).toFloat()}"
        }
        val m = BlockId("m"); val b = BlockId("b")
        val text = "a".repeat(4000)
        val article = Article(
            id = "perf",
            blocks = mapOf(
                m to MediaBlock(m, MediaKind.IMAGE),
                b to TextBlock(b, text)
            ),
            logicalOrder = listOf(m, b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = mapOf(
                m to MediaPlacement(
                    0, 100f, 100f, 100f, 100f,
                    shape = MediaShape.CUSTOM, customPolygonPoints = pts,
                    layoutContour = LayoutContourMode.OCCUPANCY_SHAPE
                )
            )
        )
        val cfg = StreamLayoutConfig(
            300f, 10f, lineSpacingMultiplier = 1f, textMediaGapPx = 5f, minTextWidth = 7f,
            layoutMode = LayoutMode.POLYGON_V2
        )
        val t0 = System.nanoTime()
        val page = ArticleLayout.layout(article, 0, cfg, measurer)
        val ms = (System.nanoTime() - t0) / 1_000_000.0
        assertTrue("页面行数不能为空", page.streams.any { it.lines.isNotEmpty() })
        val covered = page.streams.flatMap { it.lines }.sumOf { it.endOffset - it.startOffset }
        assertTrue("4000 字应被覆盖，实际 $covered", covered >= 3980)
        assertTrue("64 边多边形布局不应明显卡死（${ms}ms）", ms < 5000.0)
    }
}
