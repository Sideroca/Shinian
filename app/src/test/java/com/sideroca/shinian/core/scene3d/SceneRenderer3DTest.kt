package com.sideroca.shinian.core.scene3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneRenderer3DTest {
    @Test
    fun frameBuilderCullsAndSortsFarToNear() {
        val camera = Camera3D(
            position = Vec3(0f, 0f, 5f), target = Vec3.ZERO,
            fovYDeg = 60f, viewport = Viewport3D(200f, 200f)
        )
        val near = SceneObject3D("near", Transform3D(position = Vec3(0f, 0f, 1f)), Size3D(2f, 2f, 0.2f), layer = 0)
        val far = SceneObject3D("far", Transform3D(position = Vec3(0f, 0f, -1f)), Size3D(2f, 2f, 0.2f), layer = 0)
        val invisible = SceneObject3D("hidden", Transform3D(position = Vec3(0f, 0f, 0f)), Size3D(1f, 1f, 0.1f), visible = false)
        val scene = Scene3D(objects = listOf(far, near, invisible), camera = camera)
        val frame = SceneFrameBuilder3D.build(scene, camera, contentKeyProvider = { "content:${it.id}" })
        assertEquals(listOf("far", "near"), frame.items.map { it.objectId })
        assertEquals("content:far", frame.items.first().contentKey)
        assertTrue(frame.items.all { it.projected != null })
        assertEquals(200f, frame.viewport.width, 0.01f)
    }

    @Test
    fun cameraViewportOverrideReflectedInFrame() {
        val scene = Scene3D(objects = listOf(
            SceneObject3D("a", Transform3D(), Size3D(1f, 1f, 1f))
        ), camera = Camera3D(position = Vec3(0f, 0f, 4f), viewport = Viewport3D(100f, 100f)))
        val vp = Viewport3D(320f, 180f)
        val frame = SceneFrameBuilder3D.build(scene, viewport = vp)
        assertEquals(320f, frame.viewport.width, 0.01f)
        assertEquals(180f, frame.viewport.height, 0.01f)
        assertEquals(320f, frame.camera.viewport.width, 0.01f)
    }
}
