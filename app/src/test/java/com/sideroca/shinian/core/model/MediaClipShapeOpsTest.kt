package com.sideroca.shinian.core.model

import org.junit.Assert.*
import org.junit.Test

class MediaClipShapeOpsTest {
    private val box = MediaBox(100f, 50f, 300f, 250f) // 200x200

    @Test fun drawnShapeOutsideBoxIsClippedAndNormalized() {
        val stroke = listOf(
            MediaPoint(50f, 20f), MediaPoint(400f, 20f), MediaPoint(400f, 400f), MediaPoint(50f, 400f)
        )
        val fp = MediaClipShapeOps.fromPageStroke(stroke, box)
        assertNotNull(fp)
        for (p in fp!!.rings.first().points) {
            assertTrue(p.x in 0f..1f && p.y in 0f..1f)
        }
        // 原画远超盒子 → 裁后覆盖整个占位框
        assertEquals(1f, MediaClipShapeOps.normalizedArea(fp), 0.01f)
        assertEquals(40000f, MediaClipShapeOps.pageArea(fp, box), 0.1f)
    }

    @Test fun triangleAndCirclePresetsHaveExpectedAreas() {
        val tri = MediaClipShapeOps.preset(MediaClipPreset.TRIANGLE)!!
        assertEquals(0.5f, MediaClipShapeOps.normalizedArea(tri), 0.02f)
        assertEquals(3, tri.rings.first().points.size)
        val circle = MediaClipShapeOps.preset(MediaClipPreset.CIRCLE)!!
        assertEquals((Math.PI / 4.0).toFloat(), MediaClipShapeOps.normalizedArea(circle), 0.02f)
    }

    @Test fun holesSubtractAreaAndEvenOddContainment() {
        val outer = listOf(MediaPoint(0f, 0f), MediaPoint(1f, 0f), MediaPoint(1f, 1f), MediaPoint(0f, 1f))
        val hole = MediaRing(listOf(MediaPoint(0.25f, 0.25f), MediaPoint(0.75f, 0.25f), MediaPoint(0.75f, 0.75f), MediaPoint(0.25f, 0.75f)))
        val fp = MediaClipShapeOps.fromNormalized(outer, listOf(hole))!!
        assertEquals(0.75f, MediaClipShapeOps.normalizedArea(fp), 0.01f)
        assertFalse(MediaClipShapeOps.containsNormalized(fp, 0.5f, 0.5f))
        assertTrue(MediaClipShapeOps.containsNormalized(fp, 0.1f, 0.1f))
        val pageRings = MediaClipShapeOps.toPageRings(fp, box)
        assertEquals(100f, pageRings[0].points.minOf { it.x }, 0.01f)
        assertEquals(300f, pageRings[0].points.maxOf { it.x }, 0.01f)
    }

    @Test fun clipKeepsConcaveShape() {
        val l = listOf(
            MediaPoint(120f, 70f), MediaPoint(180f, 70f), MediaPoint(180f, 150f),
            MediaPoint(280f, 150f), MediaPoint(280f, 230f), MediaPoint(120f, 230f)
        )
        val fp = MediaClipShapeOps.fromPageStroke(l, box)!!
        assertTrue(MediaClipShapeOps.normalizedArea(fp) < 1f)
        assertTrue(MediaClipShapeOps.normalizedArea(fp) > 0.2f)
    }
}
