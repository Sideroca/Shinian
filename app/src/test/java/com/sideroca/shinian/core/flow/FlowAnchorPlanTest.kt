package com.sideroca.shinian.core.flow

import org.junit.Assert.*
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextMetrics
import com.sideroca.shinian.core.model.*
import org.junit.Test

class FlowAnchorPlanTest {
    private fun region(rows: List<Pair<Float,Float>>) = FlowRegion("r", 0, listOf(FlowRing(listOf(
        FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f, rows.last().second), FlowPoint(0f, rows.last().second)
    ))), 0, referenceWidth = 300f)

    @Test fun noAnchorsMeansDefaultNaturalFlow() {
        val r = region(listOf(0f to 5f, 5f to 20f))
        assertTrue(FlowAnchorPlan.chunks(r, 300f).isEmpty())
        assertTrue(FlowAnchorPlan.validate(r, 300f).isEmpty())
    }

    @Test fun anchorsOverrideOrderAcrossRowsAndSameRow() {
        // 形状 6 行(示意 5/7/7/7/7/5 宽度，用不同行高表示行); 锚点: #1 第2行左, #2 第1行左, #3 第3行左
        val r = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,60f), FlowPoint(0f,60f)
        ))), 0, referenceWidth = 300f, anchors = listOf(
            FlowAnchor("a2", "r", 0f, 10f, 2),
            FlowAnchor("a1", "r", 0f, 20f, 1),
            FlowAnchor("a3", "r", 0f, 30f, 3),
            FlowAnchor("a4", "r", 100f, 20f, 4) // 同行第二锚点
        ))
        val chunks = FlowAnchorPlan.plan(r, 300f, 13f).chunks.filter { it.claimedByAnchor }
        assertEquals(listOf("a1", "a2", "a3", "a4"), chunks.map { it.anchorId })
        assertEquals(listOf(1, 2, 3, 4), chunks.map { it.order })
        val a4 = chunks.last()
        assertEquals(100f, a4.spans[0].x0, 0.5f)
        assertEquals(300f, a4.spans[0].x1, 0.5f)
    }

    @Test fun anchorOutsideRegionOrHoleRejectedAndNotProduced() {
        val outer = FlowRing(listOf(FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,60f), FlowPoint(0f,60f)))
        val hole = FlowRing(listOf(FlowPoint(100f,0f), FlowPoint(200f,0f), FlowPoint(200f,60f), FlowPoint(100f,60f)))
        val r = FlowRegion("r", 0, listOf(outer, hole), 0, referenceWidth = 300f, anchors = listOf(
            FlowAnchor("inHole", "r", 150f, 20f, 1),
            FlowAnchor("outside", "r", 350f, 20f, 2),
            FlowAnchor("ok", "r", 20f, 20f, 3)
        ))
        val errors = FlowAnchorPlan.validate(r, 300f)
        assertTrue(errors.any { it.contains("inHole") })
        assertTrue(errors.any { it.contains("outside") })
        // 有锚点但存在非法锚点：plan 返回 errors 且不静默退回自然流
        val plan = FlowAnchorPlan.plan(r, 300f, 13f)
        assertTrue(plan.errors.isNotEmpty())
        assertTrue(plan.chunks.isEmpty())
    }

    @Test fun anchorsPreservedIndependentlyFromStartEnd() {
        val r = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,60f), FlowPoint(0f,60f)
        ))), 0, referenceWidth = 300f,
            start = FlowPoint(1f, 1f), end = FlowPoint(299f, 59f),
            anchors = listOf(FlowAnchor("a", "r", 50f, 20f, 1)))
        assertEquals(FlowPoint(1f, 1f), r.start)
        assertEquals(FlowPoint(299f, 59f), r.end)
        assertEquals(1, r.anchors.size)
        assertNotEquals(r.anchors[0].x, r.start!!.x)
    }

    @Test fun planAnchorsFirstThenUnclaimedNaturalWithoutOverlapOrDuplicate() {
        val r = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,78f), FlowPoint(0f,78f)
        ))), 0, referenceWidth = 300f, anchors = listOf(
            FlowAnchor("row2", "r", 0f, 13f, 1),
            FlowAnchor("row1", "r", 0f, 0f, 2),
            FlowAnchor("row2b", "r", 100f, 13f, 3)
        ))
        val res = FlowAnchorPlan.plan(r, 300f, 13f)
        assertTrue(res.errors.toString(), res.errors.isEmpty())
        val claimedChunks = res.chunks.filter { it.claimedByAnchor }
        assertEquals(listOf("row2", "row1", "row2b"), claimedChunks.map { it.anchorId })
        // 同行切分不重叠：[0,100) 和 [100,300)
        val c0 = claimedChunks.first { it.anchorId == "row2" }.spans[0]
        val c1 = claimedChunks.first { it.anchorId == "row2b" }.spans[0]
        assertEquals(0f, c0.x0, 0.01f); assertEquals(100f, c0.x1, 0.01f)
        assertEquals(100f, c1.x0, 0.01f); assertEquals(300f, c1.x1, 0.01f)
        // 尾部自然流覆盖未认领行，且 total 不重复
        val natural = res.chunks.filter { !it.claimedByAnchor }
        assertTrue(natural.isNotEmpty())
        assertTrue(natural.all { it.anchorId.startsWith("natural_") })
        assertTrue(claimedChunks.all { it.order < natural.minOf { n -> n.order } })
    }

    @Test fun invalidAnchorsReturnErrorsAndEmptyChunksNotSilentNatural() {
        val r = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,20f), FlowPoint(0f,20f)
        ))), 0, referenceWidth = 300f, anchors = listOf(FlowAnchor("a", "r", 50f, 0f, 1), FlowAnchor("b", "r", 50f, 0f, 1)))
        val res = FlowAnchorPlan.plan(r, 300f, 13f)
        assertTrue(res.errors.isNotEmpty())
        assertTrue(res.chunks.isEmpty())
    }

    @Test fun anchorLineBandTooLowRejected() {
        val r = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,20f), FlowPoint(0f,20f)
        ))), 0, referenceWidth = 300f, anchors = listOf(FlowAnchor("low", "r", 0f, 15f, 1)))
        val res = FlowAnchorPlan.plan(r, 300f, 13f)
        assertTrue(res.errors.any { it.contains("low") })
    }

    @Test fun layoutEngineUsesAnchorsFirstThenNaturalTailAndGhostAtFirstAnchor() {
        val b = BlockId("b")
        // 3 行区域，每行可放 3 字；锚点顺序 行2→行1；行3 未认领走尾部自然流
        val r = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(30f,0f), FlowPoint(30f,39f), FlowPoint(0f,39f)
        ))), 0, referenceWidth = 30f, anchors = listOf(
            FlowAnchor("a1", "r", 0f, 13f, 1),
            FlowAnchor("a2", "r", 0f, 0f, 2)
        ))
        val text = "123456789"
        val article = Article("a", blocks = mapOf(b to TextBlock(b, text)), logicalOrder = listOf(b),
            streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(r))
        val meas = object : TextMeasurer {
            override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
            override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
        }
        val opt = FlowLayoutEngine.Options(30f, 10f, defaultLineHeight = 13f, autoGrowLastRegion = false)
        val res = FlowLayoutEngine.layoutSequence(listOf(r), listOf(b to 0..8), article, opt, meas)
        assertTrue(res.anchorErrors.toString(), res.anchorErrors.isEmpty())
        val nonEmpty = res.lines.filter { it.glyphs.isNotEmpty() }
        // 行顺序：锚点1(y=13) → 锚点2(y=0) → 尾部自然流(y=26)
        assertEquals(listOf(13f, 0f, 26f), nonEmpty.take(3).map { it.y })
        val lineTexts = nonEmpty.take(3).map { ln -> ln.glyphs.joinToString("") { g -> text.substring(g.from, g.to) } }
        assertEquals(listOf("123", "456", "789"), lineTexts)
        // 空区域 ghost 落在首锚点 y=13
        val empty = FlowLayoutEngine.layoutSequence(listOf(r), emptyList(), article, opt, meas)
        assertEquals(13f, empty.lines.first().y, 0.01f)
    }
}
