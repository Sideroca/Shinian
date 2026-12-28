package com.sideroca.shinian.core.space

import org.junit.Assert.assertEquals
import org.junit.Test

class CameraTimelineTest {
    @Test
    fun evaluatesEndpointsAndInterpolatesCenterZoomRotation() {
        val script = CameraScript(
            durationMs = 1000,
            keyframes = listOf(
                CameraKeyframe(0, CameraState(centerX = 0f, centerY = 0f, zoom = 1f, rotationDeg = 350f)),
                CameraKeyframe(1000, CameraState(centerX = 100f, centerY = 50f, zoom = 4f, rotationDeg = 10f), CameraEase.LINEAR)
            )
        )
        assertEquals(0f, CameraTimeline.evaluate(script, -10).centerX, 0.01f)
        assertEquals(100f, CameraTimeline.evaluate(script, 2000).centerX, 0.01f)
        val mid = CameraTimeline.evaluate(script, 500)
        assertEquals(50f, mid.centerX, 0.01f)
        assertEquals(25f, mid.centerY, 0.01f)
        assertEquals(2f, mid.zoom, 0.02f) // 对数插值 1 ↔ 4 的中点是 2
        assertEquals(0f, mid.rotationDeg, 0.01f) // 走短弧 350→370，不是绕 -340
    }

    @Test
    fun easeInOutIsSymmetricAndEndpointExact() {
        val a = CameraKeyframe(0, CameraState(centerX = 0f), CameraEase.LINEAR)
        val b = CameraKeyframe(1000, CameraState(centerX = 100f), CameraEase.EASE_IN_OUT)
        val s = CameraScript(1000, listOf(a, b))
        assertEquals(50f, CameraTimeline.evaluate(s, 500).centerX, 0.01f)
        assertEquals(100f, CameraTimeline.evaluate(s, 1000).centerX, 0.01f)
        val q = CameraTimeline.evaluate(s, 250).centerX
        val threeQ = CameraTimeline.evaluate(s, 750).centerX
        assertEquals(100f, q + threeQ, 0.05f)
    }
}
