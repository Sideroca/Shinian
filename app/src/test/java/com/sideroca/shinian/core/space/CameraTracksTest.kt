package com.sideroca.shinian.core.space

import org.junit.Assert.assertEquals
import org.junit.Test

class CameraTracksTest {
    @Test
    fun channelsRunConcurrentlyWithIndependentEasing() {
        val script = CameraTrackScript(
            durationMs = 2000,
            tracks = listOf(
                CameraChannelTrack(CameraChannel.X, listOf(
                    ChannelKeyframe(0, 0f),
                    ChannelKeyframe(2000, 200f, CameraEase.LINEAR)
                )),
                CameraChannelTrack(CameraChannel.ZOOM, listOf(
                    ChannelKeyframe(0, 1f),
                    ChannelKeyframe(2000, 4f, CameraEase.LINEAR)
                )),
                CameraChannelTrack(CameraChannel.ROTATION, listOf(
                    ChannelKeyframe(0, 350f),
                    ChannelKeyframe(2000, 10f, CameraEase.LINEAR)
                ))
            )
        )
        val mid = script.sample(1000)
        assertEquals(100f, mid.centerX, 0.01f)
        assertEquals(2f, mid.zoom, 0.02f)
        assertEquals(0f, mid.rotationDeg, 0.01f)
        assertEquals(200f, script.sample(9999).centerX, 0.01f)
    }

    @Test
    fun bezierAndArcPathsDriveCenter() {
        val bez = CubicBezierPath(
            Vec2(0f, 0f), Vec2(0f, 100f), Vec2(100f, 100f), Vec2(100f, 0f)
        )
        assertEquals(50f, bez.pointAt(0.5f).x, 0.01f)
        assertEquals(75f, bez.pointAt(0.5f).y, 0.01f)
        val script = CameraTrackScript(
            durationMs = 1000,
            pathSegments = listOf(CameraPathSegment(0, 1000, bez, CameraEase.LINEAR))
        )
        val mid = script.sample(500)
        assertEquals(50f, mid.centerX, 0.01f)
        assertEquals(75f, mid.centerY, 0.01f)
        val arc = ArcPath(Vec2(0f, 0f), 10f, 0f, 90f)
        assertEquals(10f, arc.pointAt(0f).x, 0.01f)
        assertEquals(10f, arc.pointAt(1f).y, 0.01f)
    }
}
