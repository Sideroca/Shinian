package com.sideroca.shinian.core.flow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FlowRegionModelTest {
    private fun region(id: String, pts: List<FlowPoint>, order: Int = 0, mode: FlowRegionMode = FlowRegionMode.INDEPENDENT) =
        FlowRegion(id, 0, listOf(FlowRing(pts)), order, mode, referenceWidth = 300f)

    @Test fun wobblyRectSnapsToRect() {
        val raw = listOf(FlowPoint(10f, 12f), FlowPoint(193f, 8f), FlowPoint(198f, 102f), FlowPoint(6f, 99f))
        val r = SketchRegularizer.regularize(raw)
        assertNotNull(r)
        assertEquals(SketchPrimitive.RECT, r!!.primitive)
        assertEquals(4, r.rings[0].points.size)
        assertTrue(r.changed)
    }

    @Test fun triangleAllowedAndSnapped() {
        val raw = listOf(FlowPoint(100f, 10f), FlowPoint(190f, 190f), FlowPoint(12f, 185f), FlowPoint(100f, 100f))
        val r = SketchRegularizer.regularize(raw, options = SketchRegularizer.Options(simplifyEpsilon = 12f))
        assertNotNull(r)
        assertEquals(SketchPrimitive.TRIANGLE, r!!.primitive)
        assertEquals(3, r.rings[0].points.size)
    }

    @Test fun concaveShapeStaysConcaveNotForcedToRect() {
        val raw = listOf(FlowPoint(0f,0f), FlowPoint(200f,0f), FlowPoint(200f,80f), FlowPoint(90f,80f), FlowPoint(90f,180f), FlowPoint(0f,180f))
        val r = SketchRegularizer.regularize(raw)
        assertNotNull(r)
        assertEquals(SketchPrimitive.POLYGON, r!!.primitive)
        assertTrue(r.rings[0].points.size >= 5)
    }

    @Test fun selfIntersectRejected() {
        val bow = listOf(FlowPoint(0f,0f), FlowPoint(100f,100f), FlowPoint(100f,0f), FlowPoint(0f,100f))
        assertNull(SketchRegularizer.regularize(bow))
    }

    @Test fun markerNumbersFollowSnappedVertex() {
        val raw = listOf(FlowPoint(10f, 12f), FlowPoint(193f, 8f), FlowPoint(198f, 102f), FlowPoint(6f, 99f))
        val markers = listOf(FlowMarker("m1", 193f, 8f, 5, 1), FlowMarker("m2", 6f, 99f, 9, 3))
        val r = SketchRegularizer.regularize(raw, markers)!!
        assertEquals(5, r.markers.first { it.id == "m1" }.number)
        assertEquals(9, r.markers.first { it.id == "m2" }.number)
        assertTrue(r.markers.all { it.vertexIndex in 0..3 })
    }

    @Test fun globalOrderAndChainedLinksResolveWithoutCycles() {
        val a = region("a", listOf(FlowPoint(0f,0f), FlowPoint(100f,0f), FlowPoint(100f,100f), FlowPoint(0f,100f)), 2, FlowRegionMode.CHAINED).copy(nextIds = listOf("c"))
        val b = region("b", listOf(FlowPoint(110f,0f), FlowPoint(200f,0f), FlowPoint(200f,100f), FlowPoint(110f,100f)), 1)
        val c = region("c", listOf(FlowPoint(0f,110f), FlowPoint(100f,110f), FlowPoint(100f,200f), FlowPoint(0f,200f)), 3, FlowRegionMode.CHAINED)
        val res = FlowGraph.resolve(listOf(a, b, c))
        assertTrue(res.errors.toString(), res.errors.isEmpty())
        val chain = res.sequences.first { it.any { r -> r.id == "a" } }.map { it.id }
        assertEquals(listOf("a", "c"), chain)
        // b 独立
        assertTrue(res.sequences.any { it.map { r -> r.id } == listOf("b") })
    }

    @Test fun cycleRejected() {
        val a = region("a", listOf(FlowPoint(0f,0f), FlowPoint(100f,0f), FlowPoint(100f,100f), FlowPoint(0f,100f)), 0, FlowRegionMode.CHAINED).copy(nextIds = listOf("b"))
        val b = region("b", listOf(FlowPoint(0f,0f), FlowPoint(100f,0f), FlowPoint(100f,100f), FlowPoint(0f,100f)), 1, FlowRegionMode.CHAINED).copy(nextIds = listOf("a"))
        val res = FlowGraph.resolve(listOf(a, b))
        assertTrue(res.errors.any { it.contains("环") })
    }

    @Test fun concaveRegionSpansAndHoleSubtract() {
        val outer = listOf(FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,100f), FlowPoint(0f,100f))
        val hole = listOf(FlowPoint(100f,20f), FlowPoint(200f,20f), FlowPoint(200f,80f), FlowPoint(100f,80f))
        val r = FlowRegion("h", 0, listOf(FlowRing(outer), FlowRing(hole)), 0, referenceWidth = 300f)
        val spans = FlowRegionGeometry.spansAt(r, 50f)
        assertEquals(2, spans.size)
        assertEquals(0f, spans[0].x0, 0.01f); assertEquals(100f, spans[0].x1, 0.01f)
        assertEquals(200f, spans[1].x0, 0.01f); assertEquals(300f, spans[1].x1, 0.01f)
        // hiddenVertices 只影响显示，不影响几何
        assertTrue(FlowRegionGeometry.spansAt(r.copy(hiddenVertices = true), 50f).size == 2)
    }

    @Test fun codecRoundTripAndOldHiddenState() {
        val r = region("r", listOf(FlowPoint(0f,0f), FlowPoint(120f,0f), FlowPoint(120f,90f), FlowPoint(0f,90f)), 7, FlowRegionMode.CHAINED)
            .copy(hiddenVertices = true, markers = listOf(FlowMarker("p", 120f, 90f, 9, 2)))
        val decoded = FlowRegionCodec.decode(FlowRegionCodec.encode(listOf(r)))
        assertEquals(1, decoded.size)
        assertEquals(7, decoded[0].order)
        assertEquals(FlowRegionMode.CHAINED, decoded[0].mode)
        assertTrue(decoded[0].hiddenVertices)
        assertEquals(9, decoded[0].markers[0].number)
        assertEquals(2, decoded[0].markers[0].vertexIndex)
    }

    @Test fun flowFrameCodecRoundTripAndOldDefaultHorizontal() {
        val base = region("r", listOf(FlowPoint(0f,0f), FlowPoint(120f,0f), FlowPoint(120f,90f), FlowPoint(0f,90f)), 3)
        // 旧数据/flowFrame=null：不写字段，解出 null（默认横排）
        val plainJson = FlowRegionCodec.encode(listOf(base))
        assertTrue(!plainJson.contains("flowFrame"))
        assertNull(FlowRegionCodec.decode(plainJson).single().flowFrame)

        val vertical = base.copy(id = "v", flowFrame = FlowFrameSpec.verticalLtr())
        assertEquals(vertical, FlowRegionCodec.decode(FlowRegionCodec.encode(listOf(vertical))).single())
        val rtl = base.copy(id = "vr", flowFrame = FlowFrameSpec.verticalRtl())
        assertEquals(rtl, FlowRegionCodec.decode(FlowRegionCodec.encode(listOf(rtl))).single())
        val angled = base.copy(id = "a", flowFrame = FlowFrameSpec.angled(30f, shearDeg = 5f, origin = FlowPoint(10f, 20f)))
        assertEquals(angled, FlowRegionCodec.decode(FlowRegionCodec.encode(listOf(angled))).single())
        val ribbon = base.copy(id = "rb", flowFrame = FlowFrameSpec.ribbon(
            listOf(FlowPoint(0f, 50f), FlowPoint(200f, 100f)), width = 30f, glyphFollowPath = true
        ))
        assertEquals(ribbon, FlowRegionCodec.decode(FlowRegionCodec.encode(listOf(ribbon))).single())
    }
}
