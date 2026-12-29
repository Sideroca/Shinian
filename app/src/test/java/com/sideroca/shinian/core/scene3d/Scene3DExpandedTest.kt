package com.sideroca.shinian.core.scene3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin
import kotlin.math.cos

class Scene3DExpandedTest {

    private fun assertVec(x: Float, y: Float, z: Float, v: Vec3, eps: Float = 1e-2f) {
        assertEquals(x, v.x, eps)
        assertEquals(y, v.y, eps)
        assertEquals(z, v.z, eps)
    }

    @Test
    fun cameraControllerLookOrbitPanDollyInterpolate() {
        val cam = Camera3D(
            position = Vec3(0f, 0f, 5f), target = Vec3.ZERO,
            fovYDeg = 90f, viewport = Viewport3D(100f, 100f)
        )
        val looked = CameraController3D.lookAt(cam, Vec3(0f, 1f, 0f))
        assertEquals(1f, looked.target.y, 1e-4f)
        assertEquals(5f, looked.position.z, 1e-4f)

        // yaw 90°：+Z 位置转到 +X，距离保持 5
        val yawed = CameraController3D.orbit(cam, 90f, 0f)
        assertVec(5f, 0f, 0f, yawed.position)
        assertEquals(5f, (yawed.position - yawed.target).length(), 1e-3f)

        // pitch 30°：抬高到 y=2.5, z=4.33
        val pitched = CameraController3D.orbit(cam, 0f, 30f)
        assertVec(0f, 2.5f, 4.3301f, pitched.position)
        // 超过上限 120° 被夹到 89° 且不翻到负 z
        val clamped = CameraController3D.orbit(cam, 0f, 120f, maxPitchDeg = 89f)
        assertEquals(5f, (clamped.position - clamped.target).length(), 1e-3f)
        assertTrue(clamped.position.y < 5f)
        assertTrue(clamped.position.z > 0f)
        assertEquals(5f * sin(Math.toRadians(89.0)).toFloat(), clamped.position.y, 1e-2f)
        assertEquals(5f * cos(Math.toRadians(89.0)).toFloat(), clamped.position.z, 1e-2f)

        // panScreen：fov90, 距离5, 高100px → 世界高度10 × 像素0.1；dx=10 → 右移1
        val panned = CameraController3D.panScreen(cam, 10f, 0f)
        assertEquals(1f, panned.position.x, 1e-3f)
        assertEquals(1f, panned.target.x, 1e-3f)
        assertEquals(5f, panned.position.z, 1e-3f)

        // dolly：delta>0 靠近；最多夹到 minDistance
        val dollied = CameraController3D.dolly(cam, 2f)
        assertVec(0f, 0f, 3f, dollied.position)
        val clampedDolly = CameraController3D.dolly(cam, 100f, minDistance = 0.5f)
        assertEquals(0.5f, (clampedDolly.position - clampedDolly.target).length(), 1e-3f)

        val a = Camera3D(position = Vec3(0f, 0f, 5f), target = Vec3.ZERO, fovYDeg = 60f)
        val b = Camera3D(position = Vec3(10f, 0f, 5f), target = Vec3(0f, 0f, 0f), fovYDeg = 100f)
        val mid = CameraController3D.interpolate(a, b, 0.5f)
        assertEquals(5f, mid.position.x, 1e-3f)
        assertEquals(80f, mid.fovYDeg, 1e-3f)
        val smoothQuarter = CameraController3D.interpolateSmooth(a, b, 0.25f)
        // smoothstep(0.25)=0.15625 → x=1.5625
        assertEquals(1.5625f, smoothQuarter.position.x, 1e-3f)
    }

    @Test
    fun projectorCullsAndSortsFarToNear() {
        val camera = Camera3D(
            position = Vec3(0f, 0f, 5f), target = Vec3.ZERO,
            fovYDeg = 60f, near = 0.1f, far = 100f,
            viewport = Viewport3D(200f, 200f)
        )
        val near = SceneObject3D("near", Transform3D(position = Vec3(0f, 0f, 1f)), Size3D(2f, 2f, 0.2f))
        val far = SceneObject3D("far", Transform3D(position = Vec3(0f, 0f, -2f)), Size3D(2f, 2f, 0.2f))
        val off = SceneObject3D("off", Transform3D(position = Vec3(50f, 0f, 0f)), Size3D(1f, 1f, 0.2f))
        val hidden = SceneObject3D("hidden", Transform3D(position = Vec3(0f, 0f, 0f)), Size3D(1f, 1f, 0.2f), visible = false)
        val behind = SceneObject3D("behind", Transform3D(position = Vec3(0f, 0f, 20f)), Size3D(1f, 1f, 0.2f))
        val objects = listOf(near, far, off, hidden, behind)
        val scene = Scene3D(objects = objects, camera = camera)

        assertTrue(Scene3DProjector.isInFrustum(near, camera))
        assertTrue(Scene3DProjector.isInFrustum(far, camera))
        assertFalse(Scene3DProjector.isInFrustum(off, camera))
        assertFalse(Scene3DProjector.isInFrustum(hidden, camera))
        assertFalse(Scene3DProjector.isInFrustum(behind, camera))

        val culled = Scene3DProjector.frustumCull(objects, camera).map { it.id }.toSet()
        assertEquals(setOf("near", "far"), culled)

        val projected = Scene3DProjector.projectScene(scene)
        assertEquals(listOf("far", "near"), projected.map { it.objectId })
        assertEquals(8, projected[0].corners.size)
        assertEquals(7f, projected[0].viewDepth, 1e-2f)
        assertEquals(100f, projected[1].center.screen.x, 1e-2f)
        assertEquals(100f, projected[1].center.screen.y, 1e-2f)

        // cull=false 时前方但屏幕外的对象仍进入投影列表，隐藏/后方对象仍被 projectObject 跳过
        val allInFront = Scene3DProjector.projectObjects(objects, camera, cull = false)
        assertTrue(allInFront.any { it.objectId == "off" })
        assertFalse(allInFront.any { it.objectId == "hidden" })
        assertFalse(allInFront.any { it.objectId == "behind" })
    }

    @Test
    fun portalTraversalDepthLimitAndCameraMapping() {
        val ray = Ray3(Vec3(0f, 0f, 5f), Vec3(0f, 0f, -1f))
        val frameA = PortalFrame(origin = Vec3.ZERO, width = 4f, height = 4f)
        val frameB = PortalFrame(origin = Vec3(10f, 0f, 0f), width = 4f, height = 4f)
        val frameC = PortalFrame(origin = Vec3(20f, 0f, 3f), width = 4f, height = 4f)
        val portal1 = PortalLink("p1", frameA, targetSceneId = "B", exitFrame = frameB)
        val portal2 = PortalLink("p2", PortalFrame(origin = Vec3(10f, 0f, 3f), width = 4f, height = 4f),
            targetSceneId = "C", exitFrame = frameC)
        val portals = mapOf("A" to listOf(portal1), "B" to listOf(portal2))
        val cam = Camera3D(position = Vec3(0f, 0f, 5f), target = Vec3.ZERO)

        val state0 = PortalTraversal.initialState("A", cam)
        val result = PortalTraversal.traverse(state0, ray, portals, maxDepth = 3)
        assertEquals(listOf("p1", "p2"), result.steps.map { it.portalId })
        assertEquals("C", result.state.sceneId)
        assertEquals(2, result.state.depth)
        assertFalse(result.stoppedByDepthLimit)
        assertEquals(listOf("p1", "p2"), result.state.visitedPortalIds)
        val step1Cam = result.steps[0].camera
        assertNotNull(step1Cam)
        // 相机穿过 p1：位置到出口 frame 局部 z=-5，target 到出口原点
        assertVec(10f, 0f, -5f, step1Cam!!.position)
        assertVec(10f, 0f, 0f, step1Cam.target)

        val limited = PortalTraversal.traverse(state0, ray, portals, maxDepth = 1)
        assertEquals(listOf("p1"), limited.steps.map { it.portalId })
        assertEquals("B", limited.state.sceneId)
        assertEquals(1, limited.state.depth)
        assertTrue(limited.stoppedByDepthLimit)

        // 单步相机映射距离保持
        val mapped = PortalTraversal.mapCameraThroughPortal(cam, frameA, frameB)
        assertEquals(5f, (mapped.position - mapped.target).length(), 1e-3f)
        assertVec(10f, 0f, -5f, mapped.position)
    }
}
