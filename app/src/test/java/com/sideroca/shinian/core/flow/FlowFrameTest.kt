package com.sideroca.shinian.core.flow

import org.junit.Assert.*
import org.junit.Test

class FlowFrameTest {
    @Test fun defaultHorizontalAndVerticalPresets() {
        val h = FlowFrame.HORIZONTAL_LTR
        assertEquals(10f, h.toFlow(FlowPoint(10f, 20f))!!.x, 0.01f)
        assertEquals(20f, h.toFlow(FlowPoint(10f, 20f))!!.y, 0.01f)
        val vl = FlowFrame.verticalLtr()
        val f = vl.toFlow(FlowPoint(10f, 20f))!!
        assertEquals("竖排左起 u=向下", 20f, f.x, 0.01f)
        assertEquals("竖排左起 v=向右", 10f, f.y, 0.01f)
        val vr = FlowFrame.verticalRtl()
        val rf = vr.toFlow(FlowPoint(10f, 20f))!!
        assertEquals(20f, rf.x, 0.01f)
        assertEquals(-10f, rf.y, 0.01f)
        // 默认不是古式竖排（默认 primary 水平）
        assertEquals(0f, FlowFrame.HORIZONTAL_LTR.uAxis.y, 0.01f)
    }

    @Test fun angledAndShearRoundTrip() {
        val f = FlowFrame.angled(FlowPoint(5f, 7f), angleDeg = 30f, shearDeg = 15f)
        for ((u, v) in listOf(10f to 20f, -5f to 8f, 0f to 0f)) {
            val p = f.toPage(u, v)
            val back = f.toFlow(p)!!
            assertEquals(u, back.x, 0.01f)
            assertEquals(v, back.y, 0.01f)
        }
    }

    @Test fun verticalFramesOriginAndExtremes() {
        val b = FlowBounds(0f, 0f, 100f, 60f)
        val h = FlowFrame.HORIZONTAL_LTR.cornerExtremes(b)!!
        assertEquals(0f, h.first.x, 0.01f); assertEquals(0f, h.first.y, 0.01f)
        assertEquals(100f, h.second.x, 0.01f); assertEquals(60f, h.second.y, 0.01f)
        val vl = FlowFrame.verticalLtr().cornerExtremes(b)!!
        assertEquals(0f, vl.first.x, 0.01f); assertEquals(0f, vl.first.y, 0.01f) // 左上
        val vr = FlowFrame.verticalRtl().cornerExtremes(b)!!
        // 古式竖排显式预设：右上起、左下终
        assertEquals(100f, vr.first.x, 0.01f); assertEquals(0f, vr.first.y, 0.01f)
        assertEquals(0f, vr.second.x, 0.01f); assertEquals(60f, vr.second.y, 0.01f)
    }

    @Test fun ribbonStraightCylinderSampleProjectAndWidth() {
        // 倾斜圆柱连接屏幕左右边
        val path = FlowRibbonPath.straight(FlowPoint(0f, 50f), FlowPoint(200f, 100f))
        val segLen = path.totalLength
        assertEquals(kotlin.math.hypot(200.0, 50.0).toFloat(), segLen, 0.01f)
        val mid = path.sample(segLen / 2f, 0f)!!
        assertEquals(100f, mid.page.x, 0.01f)
        assertEquals(75f, mid.page.y, 0.01f)
        // 横向偏移 10px 后到中心线距离 10
        val off = path.sample(segLen / 2f, 10f)!!
        val proj = path.project(off.page)!!
        assertEquals(10f, proj.t, 0.05f)
        assertEquals(segLen / 2f, proj.s, 0.1f)
        assertTrue(path.contains(off.page, width = 24f))
        assertFalse(path.contains(path.sample(segLen / 2f, 20f)!!.page, width = 24f))
        assertTrue(path.ribbonOutline(24f).size >= 4)
    }

    @Test fun ribbonCurvedCenterlineCumulativeArc() {
        val path = FlowRibbonPath(listOf(
            FlowPoint(0f, 0f), FlowPoint(10f, 0f), FlowPoint(10f, 10f), FlowPoint(20f, 10f)
        ))
        assertEquals(30f, path.totalLength, 0.01f)
        val p = path.project(FlowPoint(10f, 5f))!!
        assertEquals(15f, p.s, 0.01f)
        assertEquals(0f, p.t, 0.01f)
        val p2 = path.project(FlowPoint(13f, 13f))!!
        assertEquals(23f, p2.s, 0.01f)
        assertEquals(3f, p2.t, 0.01f)
    }
}
