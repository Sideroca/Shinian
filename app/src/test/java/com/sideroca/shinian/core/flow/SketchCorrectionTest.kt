package com.sideroca.shinian.core.flow

import org.junit.Assert.*
import org.junit.Test

class SketchCorrectionTest {
    private fun rect(x0: Float, y0: Float, x1: Float, y1: Float) = listOf(
        FlowPoint(x0, y0), FlowPoint(x1, y0), FlowPoint(x1, y1), FlowPoint(x0, y1)
    )

    @Test fun rawKeepsExactPointsAndComputesArea() {
        val raw = rect(0f, 0f, 10f, 10f)
        val r = SketchCorrection.correct(raw, SketchCorrectionMode.RAW)!!
        assertEquals(raw, r.sourceStroke)
        assertEquals(100f, r.area, 0.01f)
        assertEquals(raw, r.effectiveRings.first().points)
        assertFalse(r.selfIntersecting)
    }

    @Test fun polygonizeSimplifiesWobbleStraightLinesWithoutSnappingShape() {
        // 梯形带手抖点：不吸附成矩形，只轻简化
        val raw = listOf(
            FlowPoint(0f, 0f), FlowPoint(20f, 1f), FlowPoint(40f, 0f),
            FlowPoint(35f, 20f), FlowPoint(32f, 40f),
            FlowPoint(10f, 39f), FlowPoint(0f, 20f)
        )
        val r = SketchCorrection.correct(raw, SketchCorrectionMode.POLYGONIZE,
            SketchCorrectionOptions(polygonEpsilon = 2f))!!
        assertTrue(r.sourceStroke == raw)
        assertTrue(r.effectiveRings.first().points.size <= raw.size)
        assertTrue("POLYGONIZE 不应硬吸附成矩形，至少保留斜边/非轴对齐点", r.effectiveRings.first().points.any { it.x != 0f && it.x != 40f && it.x != 10f })
        assertTrue(r.area > 0f)
    }

    @Test fun rawAreaForConcavePolygon() {
        val raw = listOf(
            FlowPoint(0f, 0f), FlowPoint(20f, 0f), FlowPoint(20f, 10f),
            FlowPoint(10f, 10f), FlowPoint(10f, 30f), FlowPoint(0f, 30f)
        )
        val r = SketchCorrection.correct(raw, SketchCorrectionMode.RAW)!!
        // L 形：20*10 + 10*20 = 400
        assertEquals(400f, r.area, 0.01f)
    }

    @Test fun fillTouchesEveryGridCellAndFillsInterior() {
        // 3x3 格 (cell=10)：轮廓线上的格子 + 内部格子全部涂满
        val raw = rect(0f, 0f, 30f, 30f)
        val r = SketchCorrection.correct(raw, SketchCorrectionMode.FILL,
            SketchCorrectionOptions(cellSize = 10f))!!
        assertEquals(9, r.cellCount)
        assertEquals(900f, r.area, 0.01f)
        assertTrue(r.effectiveRings.isNotEmpty())
        assertEquals(30f, r.effectiveRings.first().points.maxOf { it.x }, 0.01f)
        assertTrue(r.sourceStroke == raw)
    }

    @Test fun fillOpenLinePaintsCellsItPassesAndTreatedAsRegionArea() {
        // 斜线经过的格子全部涂满，即使不闭合也可得到 FILL 区域
        val line = listOf(FlowPoint(1f, 1f), FlowPoint(28f, 18f))
        val r = SketchCorrection.correct(line, SketchCorrectionMode.FILL,
            SketchCorrectionOptions(cellSize = 10f), closed = false)!!
        assertTrue(r.cellCount >= 2)
        assertEquals(r.cellCount * 100f, r.area, 0.01f)
        assertTrue(r.components.isNotEmpty())
        assertTrue(r.effectiveRings.first().points.isNotEmpty())
    }

    @Test fun fillProducesRectangularCellAlignedBoundary() {
        val raw = rect(2f, 3f, 27f, 29f) // 经过 3x3 格
        val r = SketchCorrection.correct(raw, SketchCorrectionMode.FILL,
            SketchCorrectionOptions(cellSize = 10f))!!
        assertEquals(9, r.cellCount)
        // 所有轮廓点都应落在 10px 网格交点上
        for (p in r.effectiveRings.first().points) {
            assertEquals(0f, p.x % 10f, 0.01f)
            assertEquals(0f, p.y % 10f, 0.01f)
        }
    }

    @Test fun rawSelfIntersectingStillComputesArea() {
        val bowtie = listOf(
            FlowPoint(0f, 0f), FlowPoint(10f, 10f), FlowPoint(10f, 0f), FlowPoint(0f, 10f)
        )
        val r = SketchCorrection.correct(bowtie, SketchCorrectionMode.RAW)!!
        assertTrue(r.selfIntersecting)
        assertTrue(r.area >= 0f)
    }

    @Test fun regionAreaSubtractsHolesAndScalesX() {
        val outer = FlowRing(rect(0f, 0f, 20f, 20f))
        val hole = FlowRing(rect(5f, 5f, 15f, 15f))
        val region = FlowRegion("r", 0, listOf(outer, hole), 0, referenceWidth = 20f)
        assertEquals(300f, SketchCorrection.regionArea(region), 0.01f)
        assertEquals(600f, SketchCorrection.regionArea(region, scaleX = 2f), 0.01f)
    }

    @Test fun fillOpenPolylinesFillEveryTouchedCell() {
        val source = listOf(
            FlowPoint(1f, 1f), FlowPoint(8f, 2f),
            FlowPoint(31f, 31f), FlowPoint(38f, 32f)
        )
        val r = SketchCorrection.correct(source, SketchCorrectionMode.FILL,
            SketchCorrectionOptions(cellSize = 10f), closed = false)!!
        assertTrue(r.cellCount >= 5)
        assertEquals(r.cellCount * 100f, r.area, 0.01f)
        assertTrue(r.components.isNotEmpty())
    }
}
