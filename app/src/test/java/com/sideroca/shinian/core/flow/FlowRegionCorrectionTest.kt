package com.sideroca.shinian.core.flow

import org.junit.Assert.*
import org.junit.Test

class FlowRegionCorrectionTest {
    private fun square(x0: Float, y0: Float, x1: Float, y1: Float) = listOf(
        FlowPoint(x0, y0), FlowPoint(x1, y0), FlowPoint(x1, y1), FlowPoint(x0, y1)
    )

    @Test fun createFromStrokeStoresSourceAndEffectiveRingsByMode() {
        val raw = square(0f, 0f, 30f, 30f)
        val fill = FlowRegionCorrection.createFromStroke("f", 0, 0, raw, SketchCorrectionMode.FILL,
            SketchCorrectionOptions(cellSize = 10f))!!
        assertEquals(raw, fill.region.sourceStroke)
        assertEquals(SketchCorrectionMode.FILL, fill.region.correctionMode)
        assertEquals(900f, FlowRegionCorrection.area(fill.region), 0.01f)
        assertEquals(9, fill.sketch.cellCount)
        assertEquals(fill.sketch.components.first().outer, fill.region.rings.first())

        val poly = FlowRegionCorrection.createFromStroke("p", 0, 0, raw, SketchCorrectionMode.POLYGONIZE)!!
        assertEquals(SketchCorrectionMode.POLYGONIZE, poly.region.correctionMode)
        assertEquals(900f, FlowRegionCorrection.area(poly.region), 0.01f)
        assertEquals(raw, poly.region.sourceStroke)
    }

    @Test fun switchingModesKeepsSourceStrokeAndChangesOnlyEffectiveRings() {
        // 手抖矩形：FILL 吸附格子，POLYGONIZE 保留原近似点，RAW 原样
        val raw = listOf(
            FlowPoint(2f, 3f), FlowPoint(28f, 1f), FlowPoint(29f, 28f), FlowPoint(1f, 29f)
        )
        val base = FlowRegion("r", 0, listOf(FlowRing(raw)), 0, referenceWidth = 30f,
            sourceStroke = raw, correctionMode = SketchCorrectionMode.RAW)
        val polyRes = FlowRegionCorrection.correct(base, SketchCorrectionMode.POLYGONIZE,
            SketchCorrectionOptions(polygonEpsilon = 0.1f))!!
        val fillRes = FlowRegionCorrection.correct(polyRes.region, SketchCorrectionMode.FILL,
            SketchCorrectionOptions(cellSize = 10f))!!
        val rawRes = FlowRegionCorrection.correct(fillRes.region, SketchCorrectionMode.RAW)!!
        // sourceStroke 始终不变
        assertEquals(raw, polyRes.region.sourceStroke)
        assertEquals(raw, fillRes.region.sourceStroke)
        assertEquals(raw, rawRes.region.sourceStroke)
        // 三种 effective 几何各自成立，面积都由 rings 派生
        assertTrue(fillRes.sketch.cellCount >= 4)
        assertEquals(fillRes.sketch.area, FlowRegionCorrection.area(fillRes.region), 0.01f)
        assertEquals(SketchCorrectionMode.RAW, rawRes.region.correctionMode)
        assertEquals(raw, rawRes.region.rings.first().points)
        // 非有效字段保留
        val withOrder = base.copy(order = 7, anchors = listOf(FlowAnchor("a", "r", 0f, 0f, 1)))
        val switched = FlowRegionCorrection.correct(withOrder, SketchCorrectionMode.FILL,
            SketchCorrectionOptions(cellSize = 10f))!!
        assertEquals(7, switched.region.order)
        assertEquals(withOrder.anchors, switched.region.anchors)
    }

    @Test fun invalidSelfIntersectingStrokeRejectedAndPreviousStateCanBeKept() {
        val bowtie = listOf(FlowPoint(0f,0f), FlowPoint(10f,10f), FlowPoint(10f,0f), FlowPoint(0f,10f))
        val res = FlowRegionCorrection.createFromStroke("b", 0, 0, bowtie, SketchCorrectionMode.RAW)
        assertNull("FlowRegion 布局不接受自交几何；调用方应保留上一合法状态", res)
    }

    @Test fun correctionModeAffectsSpansAndContainsConsistently() {
        // 斜三角形经 FILL 后变成格子阶梯，spans/contains 由 effective rings 统一决定
        val tri = listOf(FlowPoint(0f,0f), FlowPoint(40f,0f), FlowPoint(0f,40f))
        val res = FlowRegionCorrection.createFromStroke("t", 0, 0, tri, SketchCorrectionMode.FILL,
            SketchCorrectionOptions(cellSize = 10f))!!
        val r = res.region
        val spans = FlowRegionGeometry.spansAt(r, 35f, 1f)
        assertTrue(spans.isNotEmpty())
        assertTrue(FlowRegionCorrection.contains(r, 5f, 35f, 1f))
        assertFalse(FlowRegionCorrection.contains(r, 39f, 39f, 1f))
        // 面积和包含都来自同一份 effectiveRings
        assertEquals(res.sketch.area, FlowRegionCorrection.area(r), 0.01f)
    }

    @Test fun areaScalesWithContentWidth() {
        val raw = square(0f, 0f, 20f, 20f)
        val r = FlowRegionCorrection.createFromStroke("s", 0, 0, raw, SketchCorrectionMode.RAW,
            referenceWidth = 30f)!!.region
        assertEquals(400f, FlowRegionCorrection.area(r, 1f), 0.01f)
        // 只缩放 x：20x20 在 x*2 后为 40x20 = 800
        assertEquals(800f, FlowRegionCorrection.areaInContentWidth(r, 60f), 0.01f)
    }
}
