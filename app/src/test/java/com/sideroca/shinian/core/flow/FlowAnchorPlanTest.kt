package com.sideroca.shinian.core.flow

import org.junit.Assert.*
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
        val chunks = FlowAnchorPlan.chunks(r, 300f)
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
        val chunks = FlowAnchorPlan.chunks(r, 300f)
        assertEquals(listOf("ok"), chunks.map { it.anchorId })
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
}
