package com.sideroca.shinian.core.flow

import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.core.layout.CaretAffinity
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextMetrics
import com.sideroca.shinian.core.model.*
import org.junit.Assert.*
import org.junit.Test

class FlowAnchorGridTest {
    private val bigMeas = object : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, 0f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
            TextMetrics(10f, -fontSizePx, 0f)
    }
    private fun rect(id: String = "r", top: Float = 0f, bottom: Float = 120f) =
        FlowRegion(id, 0, listOf(FlowRing(listOf(
            FlowPoint(0f, top), FlowPoint(100f, top), FlowPoint(100f, bottom), FlowPoint(0f, bottom)
        ))), 0, referenceWidth = 100f)

    @Test fun lineGridRowMathAndRowYs() {
        val r = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f, 0f), FlowPoint(100f, 0f), FlowPoint(100f, 60f), FlowPoint(0f, 60f)
        ))), 0, referenceWidth = 100f)
        val grid = FlowAnchorPlan.gridFor(r, 13f)
        assertEquals(0f, grid.yForRow(0), 0.01f)
        assertEquals(39f, grid.yForRow(3), 0.01f)
        assertEquals(2, grid.rowIndexForY(25f))
        assertEquals(26f, grid.snapY(25f), 0.01f)
        assertEquals(listOf(0f, 13f, 26f, 39f), grid.rowYs().map { Math.round(it).toFloat() })
    }

    @Test fun layoutExposesRegionMaxLineHeightGridForMixedSizes() {
        val b = BlockId("b")
        val block = TextBlock(b, "a\nbcdef", spans = listOf(
            TextSpan(0, 1, TextStyle(fontScale = 1f)),
            TextSpan(2, 7, TextStyle(fontScale = 3f))
        ))
        val r = rect("r", 0f, 90f)
        val article = Article(
            "a", blocks = mapOf(b to block), logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap(), flowRegions = listOf(r),
            flowBlockRegions = mapOf(b to "r")
        )
        val cfg = StreamLayoutConfig(100f, 10f, 1f, 0f, simpleFlow = true)
        val s = EditorSession(article)
        val page = s.layout(cfg, bigMeas)
        val fp = s.flowPageFor(page)!!
        val grid = fp.gridFor("r")
        assertNotNull(grid)
        assertEquals(30f, grid!!.lineHeight, 0.01f)
        assertEquals(0f, grid.top, 0.01f)
        assertEquals(30f, s.flowRegionGrid("r")!!.lineHeight, 0.01f)
        // baseLineHeight 是 13，但锚点必须按区域实际网格 30 校验
        val anchor = FlowAnchor("a", "r", 0f, 30f, 1)
        val candidate = r.copy(anchors = listOf(anchor))
        assertTrue(FlowAnchorPlan.validate(candidate, 100f, grid.validLineHeight).isEmpty())
        assertTrue(FlowAnchorPlan.validate(candidate, 100f, 13f).any { it.contains("未对齐") })
        assertTrue(s.addFlowAnchor("r", anchor))
    }

    @Test fun estimateRegionGridMatchesLayoutGrid() {
        val b = BlockId("b")
        val block = TextBlock(b, "abcdefgh", spans = listOf(TextSpan(0, 8, TextStyle(fontScale = 2f))))
        val r = rect("r", 0f, 200f)
        val article = Article(
            "a", blocks = mapOf(b to block), logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap(), flowRegions = listOf(r)
        )
        val opt = FlowLayoutEngine.Options(100f, 10f, defaultLineHeight = 13f)
        val fragments = listOf(b to 0..7)
        val est = FlowLayoutEngine.estimateRegionGrid(r, article, fragments, opt, bigMeas)
        val res = FlowLayoutEngine.layoutSequence(listOf(r), fragments, article, opt, bigMeas)
        val grid = res.regionGrids["r"]
        assertNotNull(grid)
        assertEquals(20f, est.lineHeight, 0.01f)
        assertEquals(est.lineHeight, grid!!.lineHeight, 0.01f)
        assertEquals(est.top, grid.top, 0.01f)
    }

    @Test fun anchorOnEstimatedGridWorksWhenLayoutNotPrecomputed() {
        // 无 layout 配置也能拿到默认网格；有配置但未 layout 时走 estimator 同规则
        val b = BlockId("b")
        val block = TextBlock(b, "abc", spans = listOf(TextSpan(0, 3, TextStyle(fontScale = 3f))))
        val r = rect("r", 0f, 120f)
        val article = Article(
            "a", blocks = mapOf(b to block), logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap(), flowRegions = listOf(r)
        )
        val s = EditorSession(article, CaretPosition(0, StreamId("s"), b, 3, CaretAffinity.DOWNSTREAM))
        assertTrue(s.addFlowAnchor("r", FlowAnchor("a", "r", 0f, 30f, 1)))
    }
}
