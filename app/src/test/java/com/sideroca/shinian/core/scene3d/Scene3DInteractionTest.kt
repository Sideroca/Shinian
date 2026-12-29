package com.sideroca.shinian.core.scene3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Scene3DInteractionTest {

    private fun assertVec(x: Float, y: Float, z: Float, v: Vec3, eps: Float = 1e-2f) {
        assertEquals(x, v.x, eps)
        assertEquals(y, v.y, eps)
        assertEquals(z, v.z, eps)
    }

    private fun baseCamera(): Camera3D = Camera3D(
        position = Vec3(0f, 0f, 5f), target = Vec3.ZERO,
        fovYDeg = 90f, near = 0.1f, far = 100f,
        viewport = Viewport3D(100f, 100f)
    )

    private fun baseScene(): Scene3D = Scene3D(
        id = "A",
        camera = baseCamera(),
        objects = listOf(
            SceneObject3D("near", Transform3D(position = Vec3(0f, 0f, 1f)), Size3D(2f, 2f, 0.2f)),
            SceneObject3D("far", Transform3D(position = Vec3(0f, 0f, -2f)), Size3D(2f, 2f, 0.2f)),
            SceneObject3D("off", Transform3D(position = Vec3(50f, 0f, 0f)), Size3D(1f, 1f, 0.2f))
        )
    )

    @Test
    fun tapSelectsNearestAndEmptyClears() {
        val state = Scene3DInteraction.initial(baseScene())
        val selected = Scene3DInteraction.tap(state, Vec2(50f, 50f))
        assertEquals("near", selected.selectedObjectId)
        assertNotNull(selected.lastHit)
        assertEquals("near", selected.lastHit!!.objectId)
        assertEquals(3.9f, selected.lastHit!!.distance, 1e-2f)

        val cleared = Scene3DInteraction.tap(selected, Vec2(1f, 1f))
        assertNull(cleared.selectedObjectId)
        assertNull(cleared.lastHit)
    }

    @Test
    fun dragOrbitPanAndZoom() {
        val state = Scene3DInteraction.initial(baseScene())

        // orbit：dx=90px、1°/px → yaw 90°，相机从 (0,0,5) 绕原点转到 (5,0,0)
        val yawed = Scene3DInteraction.dragOrbit(state, 90f, 0f, degPerPx = 1f)
        assertVec(5f, 0f, 0f, yawed.camera.position)
        assertEquals(5f, (yawed.camera.position - yawed.camera.target).length(), 1e-3f)
        assertVec(5f, 0f, 0f, yawed.scene.camera.position)

        // 向上拖 30px（dy=-30）抬高相机：pitch +30°
        val pitched = Scene3DInteraction.dragOrbit(state, 0f, -30f, degPerPx = 1f)
        assertVec(0f, 2.5f, 4.3301f, pitched.camera.position)

        // 选中 near 后 orbit 以对象中心 (0,0,1) 为 pivot：
        val selected = Scene3DInteraction.tap(state, Vec2(50f, 50f))
        val orbitSelected = Scene3DInteraction.dragOrbit(selected, 90f, 0f, degPerPx = 1f)
        assertVec(4f, 0f, 1f, orbitSelected.camera.position)
        assertVec(0f, 0f, 1f, orbitSelected.camera.target)

        // panScreen：fov90/距离5/高100px → 0.1 世界单位/px，dx=10 → +X 1
        val panned = Scene3DInteraction.dragPan(state, 10f, 0f)
        assertEquals(1f, panned.camera.position.x, 1e-3f)
        assertEquals(1f, panned.camera.target.x, 1e-3f)
        assertEquals(1f, Scene3DInteraction.drag(state, DragMode.PAN, 10f, 0f).camera.target.x, 1e-3f)

        // zoom：factor=0.5 → 距离 5→2.5
        val zoomed = Scene3DInteraction.zoom(state, 0.5f)
        assertEquals(2.5f, zoomed.camera.position.z, 1e-3f)
        assertEquals(2.5f, (zoomed.camera.position - zoomed.camera.target).length(), 1e-3f)
        val zoomedDelta = Scene3DInteraction.zoomByDelta(state, 1f)
        assertEquals(2.5f, zoomedDelta.camera.position.z, 1e-3f)
        val minClamped = Scene3DInteraction.zoom(state, 0.0001f, minDistance = 0.2f)
        assertEquals(0.2f, (minClamped.camera.position - minClamped.camera.target).length(), 1e-3f)
    }

    @Test
    fun doubleTapFocusesTargetAndPortalThroughMapsCamera() {
        val state = Scene3DInteraction.initial(baseScene())
        val focused = Scene3DInteraction.doubleTap(state, Vec2(50f, 50f))
        assertEquals("near", focused.selectedObjectId)
        assertVec(0f, 0f, 1f, focused.camera.target)
        assertVec(0f, 0f, 5f, focused.camera.position)
        assertVec(0f, 0f, 1f, focused.scene.camera.target)

        // portal：A 中 p1 命中后切到 B，相机按出口 frame 映射
        val frameA = PortalFrame(origin = Vec3.ZERO, width = 4f, height = 4f)
        val frameB = PortalFrame(origin = Vec3(10f, 0f, 0f), width = 4f, height = 4f)
        val portal = PortalLink("p1", frameA, targetSceneId = "B", exitFrame = frameB)
        val portals = mapOf("A" to listOf(portal))
        val ray = Ray3(Vec3(0f, 0f, 5f), Vec3(0f, 0f, -1f))
        val moved = Scene3DInteraction.portalThrough(state, ray, portals, maxDepth = 3)
        assertEquals("B", moved.sceneId)
        assertEquals("B", moved.scene.id)
        assertNull(moved.selectedObjectId)
        assertNotNull(moved.lastPortalTraversal)
        assertEquals(listOf("p1"), moved.lastPortalTraversal!!.steps.map { it.portalId })
        assertVec(10f, 0f, -5f, moved.camera.position)
        assertVec(10f, 0f, 0f, moved.camera.target)

        // 未命中任何 portal 时状态不变
        val missRay = Ray3(Vec3(5f, 0f, 5f), Vec3(0f, 0f, -1f))
        assertTrue(Scene3DInteraction.portalThrough(state, missRay, portals) == state)
    }
}
