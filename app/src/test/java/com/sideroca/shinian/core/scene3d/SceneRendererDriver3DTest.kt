package com.sideroca.shinian.core.scene3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneRendererDriver3DTest {
    private class FakeRenderer : SceneRenderer {
        val frames = ArrayList<SceneFrame3D>()
        var released = false
        override fun render(frame: SceneFrame3D) { frames.add(frame) }
        override fun release() { released = true }
    }

    @Test
    fun driverBuildsAndDispatchesFrameAndReleases() {
        val r = FakeRenderer()
        val driver = SceneRendererDriver3D(r)
        val camera = Camera3D(position = Vec3(0f, 0f, 5f), target = Vec3.ZERO, viewport = Viewport3D(200f, 100f))
        val obj = SceneObject3D("card", Transform3D(), Size3D(2f, 2f, 0.1f))
        val scene = Scene3D(id = "room", objects = listOf(obj), camera = camera)
        val frame = driver.draw(scene, timeSec = 1.5f, contentKeyProvider = { "tex:${it.id}" })
        assertEquals(1L, driver.frameCount)
        assertEquals(1, r.frames.size)
        assertEquals("room", frame.sceneId)
        assertEquals(1.5f, frame.timeSec, 0.001f)
        assertEquals("tex:card", frame.items.single().contentKey)
        assertTrue(r.frames[0].items.isNotEmpty())
        driver.release()
        assertTrue(r.released)
    }
}
