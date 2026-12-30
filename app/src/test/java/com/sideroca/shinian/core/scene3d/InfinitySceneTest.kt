package com.sideroca.shinian.core.scene3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InfinitySceneTest {

    private fun slots(n: Int): List<InfinitySlot3D> = (0 until n).map { i ->
        InfinitySlot3D(
            index = i,
            position = Vec3(-400f + i * 8f, (i % 7) * 20f - 60f, (i % 5) * 10f - 20f),
            rotation = Quat.IDENTITY,
            widthPx = 47f,
            heightPx = 31f,
            phaseDeg = i * 2.5f,
            spinDegPerSec = -36f
        )
    }

    @Test
    fun filmCameraUsesGateHorizontalHalfField() {
        val cam = InfinityScene.filmCamera(Viewport3D(1920f, 1080f))
        assertEquals(6470f, cam.position.z, 1e-3f)
        assertEquals(0f, cam.position.x, 1e-6f)
        // horizontal half-tan = 480/6470 → fovY ≈ 4.78° for 16:9
        assertTrue(cam.fovYDeg in 4.0f..5.5f)
        assertEquals(1920f, cam.viewport.width, 0.01f)
    }

    @Test
    fun buildObjectsAppliesMotionAndScale() {
        val s = slots(3)
        val spec = InfinityMotionSpec(spinEnabled = true, spinDegPerSec = -36f, leanEnabled = false)
        val t0 = InfinityScene.buildObjects(s, 0f, spec)
        val t1 = InfinityScene.buildObjects(s, 1f, spec)
        assertEquals(3, t0.size)
        assertEquals(47f / 5.01f, t0[0].transform.scale.x, 1e-3f)
        // 1 秒后每个盒子绕 local Z 转过 −36°
        val d = t0[0].transform.rotationQuat!!.conjugate() * t1[0].transform.rotationQuat!!
        assertTrue(d.w < 0.999f)
        assertEquals("infinity:1", t0[1].id)
        assertEquals("infinityBox", t0[0].kind)
    }

    @Test
    fun buildFrameProjectsAndSortsVisibleSlots() {
        val s = slots(8).filter { it.position.z < 50f }   // 都在相机前
        val cam = InfinityScene.filmCamera(Viewport3D(800f, 600f))
        val frame = InfinityScene.buildFrame(s, timeSec = 2f, spec = InfinityMotionSpec(leanEnabled = false), camera = cam)
        assertEquals("infinity", frame.sceneId)
        assertEquals(800f, frame.viewport.width, 0.01f)
        assertTrue(frame.items.isNotEmpty())
        assertTrue(frame.items.all { it.projected != null })
        assertTrue(frame.items.all { it.contentKey == "infinityBox" })
        // 远→近：viewDepth 递增
        val depths = frame.items.mapNotNull { it.projected?.viewDepth }
        assertEquals(depths.sortedDescending(), depths)
        assertEquals("infinityBox", frame.items.first().kind)
    }
}
