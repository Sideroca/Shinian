package com.sideroca.shinian.core.scene3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Scene3DCoreTest {

    private fun assertVec(x: Float, y: Float, z: Float, v: Vec3, eps: Float = 1e-3f) {
        assertEquals(x, v.x, eps)
        assertEquals(y, v.y, eps)
        assertEquals(z, v.z, eps)
    }

    @Test
    fun vec3BasicsAndMat4Composition() {
        assertEquals(0f, Vec3.UNIT_X.dot(Vec3.UNIT_Y), 1e-6f)
        assertVec(0f, 0f, 1f, Vec3.UNIT_X.cross(Vec3.UNIT_Y))
        assertEquals(1f, Vec3(3f, 4f, 0f).normalized().length(), 1e-5f)

        // 先缩放 2 再平移 3：p=1 -> 2 -> 5
        val m = Mat4.translation(3f, 0f, 0f) * Mat4.scale(2f, 2f, 2f)
        assertEquals(5f, m.mapPoint(Vec3(1f, 0f, 0f)).x, 1e-4f)
        // 绕 Z 转 90°：(1,0,0) -> (0,1,0)
        assertVec(0f, 1f, 0f, Mat4.rotationZ(90f).mapPoint(Vec3(1f, 0f, 0f)))
        // 逆矩阵往返
        val p = Vec3(2f, -3f, 4f)
        val inv = m.inverse()
        assertNotNull(inv)
        val back = inv!!.mapPoint(m.mapPoint(p))
        assertVec(p.x, p.y, p.z, back)
        assertNull(Mat4.scale(0f, 1f, 1f).inverse())
    }

    @Test
    fun perspectiveCameraProjectsAndInvertsToRay() {
        val cam = Camera3D(
            position = Vec3(0f, 0f, 5f),
            target = Vec3.ZERO,
            fovYDeg = 90f,
            near = 0.1f,
            far = 100f,
            viewport = Viewport3D(200f, 100f)
        )
        val origin = cam.project(Vec3.ZERO)
        assertNotNull(origin)
        assertEquals(100f, origin!!.screen.x, 1e-3f)
        assertEquals(50f, origin.screen.y, 1e-3f)
        assertEquals(5f, origin.viewDepth, 1e-3f)
        assertTrue(origin.inFrustum)

        // fov=90, aspect=2：世界 (1,1,0) -> ndc (0.1,0.2) -> screen (110,40)
        val p = cam.project(Vec3(1f, 1f, 0f))!!
        assertEquals(110f, p.screen.x, 1e-3f)
        assertEquals(40f, p.screen.y, 1e-3f)
        assertEquals(0.1f, p.ndc.x, 1e-4f)
        assertEquals(0.2f, p.ndc.y, 1e-4f)
        assertTrue(p.inFrustum)

        // 屏幕点反求射线穿过同一世界点
        val ray = cam.screenRay(p.screen)
        assertEquals(5f, ray.origin.z, 1e-4f)
        val toPoint = Vec3(1f, 1f, 0f) - ray.origin
        val distanceToRay = toPoint.cross(ray.direction).length()
        assertTrue("ray should pass through world point, err=$distanceToRay", distanceToRay < 1e-3f)

        // 相机后方不可见
        assertNull(cam.project(Vec3(0f, 0f, 6f)))
    }

    @Test
    fun orientationChangesBasisAndCenter() {
        val cam = Camera3D(
            position = Vec3(5f, 0f, 0f),
            target = Vec3.ZERO,
            fovYDeg = 60f,
            viewport = Viewport3D(120f, 80f)
        )
        assertVec(-1f, 0f, 0f, cam.basis().forward)
        val center = cam.project(Vec3.ZERO)!!
        assertEquals(60f, center.screen.x, 1e-2f)
        assertEquals(40f, center.screen.y, 1e-2f)
        // 屏幕中心射线朝向 target
        val ray = cam.screenRay(Vec2(60f, 40f))
        assertVec(-1f, 0f, 0f, ray.direction)
    }

    @Test
    fun orthographicCameraIsParallelAndInvertible() {
        val cam = Camera3D(
            position = Vec3(0f, 0f, 5f),
            target = Vec3.ZERO,
            mode = ProjectionMode.ORTHOGRAPHIC,
            orthoHeight = 10f,
            near = 0.1f,
            far = 100f,
            viewport = Viewport3D(200f, 100f)
        )
        val p = cam.project(Vec3(2f, 1f, 0f))!!
        // halfW=10, halfH=5
        assertEquals(120f, p.screen.x, 1e-3f)
        assertEquals(40f, p.screen.y, 1e-3f)
        assertEquals(5f, p.viewDepth, 1e-3f)

        val ray = cam.screenRay(p.screen)
        assertEquals(2f, ray.origin.x, 1e-3f)
        assertEquals(1f, ray.origin.y, 1e-3f)
        assertEquals(4.9f, ray.origin.z, 1e-3f)
        assertVec(0f, 0f, -1f, ray.direction)
        // 沿射线的点仍投影回同一屏幕点
        val p2 = cam.project(ray.pointAt(4.9f))!!
        assertEquals(p.screen.x, p2.screen.x, 1e-3f)
        assertEquals(p.screen.y, p2.screen.y, 1e-3f)
    }

    @Test
    fun hitTestAndDepthSortBasic() {
        val camera = Camera3D(
            position = Vec3(0f, 0f, 5f), target = Vec3.ZERO,
            fovYDeg = 60f, viewport = Viewport3D(200f, 200f)
        )
        val near = SceneObject3D(
            id = "near", transform = Transform3D(position = Vec3(0f, 0f, 1f)),
            size = Size3D(2f, 2f, 0.2f)
        )
        val far = SceneObject3D(
            id = "far", transform = Transform3D(position = Vec3(0f, 0f, -2f)),
            size = Size3D(2f, 2f, 0.2f)
        )
        val scene = Scene3D(objects = listOf(far, near), camera = camera)

        val hit = Scene3DMath.hitTestScreen(scene, Vec2(100f, 100f))
        assertNotNull(hit)
        assertEquals("near", hit!!.objectId)
        assertEquals(3.9f, hit.distance, 1e-2f)

        // 远→近：far 在前，near 在后
        val sorted = Scene3DMath.sortFarToNear(scene.objects, camera)
        assertEquals(listOf("far", "near"), sorted.map { it.id })
        // 近→远反向
        assertEquals(listOf("near", "far"), Scene3DMath.sortNearToFar(scene.objects, camera).map { it.id })

        // 屏幕边缘不命中
        assertNull(Scene3DMath.hitTestScreen(scene, Vec2(1f, 1f)))

        // 相同距离时 layer 高者优先
        val a = SceneObject3D("low", Transform3D(position = Vec3(-3f, 0f, 0f)), Size3D(1f, 1f, 0.2f), layer = 0)
        val b = SceneObject3D("high", Transform3D(position = Vec3(-3f, 0f, 0f)), Size3D(1f, 1f, 0.2f), layer = 2)
        val tie = Scene3DMath.hitTest(listOf(b, a), Ray3(Vec3(-3f, 0f, 5f), Vec3(0f, 0f, -1f)))
        assertEquals("high", tie!!.objectId)
    }

    @Test
    fun rotatedObjectHitUsesInverseTransform() {
        val obj = SceneObject3D(
            id = "rot",
            transform = Transform3D(position = Vec3.ZERO, rotationDeg = Vec3(0f, 90f, 0f)),
            size = Size3D(4f, 2f, 0.2f)
        )
        // 绕 Y 转 90° 后局部 X 轴变成世界 -Z/+Z；从正前方 (0,0,2.5) 沿 -Z 仍会命中中心
        val ray = Ray3(Vec3(0f, 0f, 2.5f), Vec3(0f, 0f, -1f))
        val hit = Scene3DMath.rayIntersectObject(obj, ray)
        assertNotNull(hit)
        assertEquals("rot", hit!!.objectId)
        assertEquals(0f, hit.localPoint.z, 0.05f)
        // 局部 y 超界则不命中
        assertNull(Scene3DMath.rayIntersectObject(obj, Ray3(Vec3(0f, 3f, 2.5f), Vec3(0f, 0f, -1f))))
    }

    @Test
    fun portalFrameAndRayTransitionDraft() {
        val frame = PortalFrame(
            origin = Vec3.ZERO, right = Vec3.UNIT_X, up = Vec3.UNIT_Y,
            width = 4f, height = 4f
        )
        val ray = Ray3(Vec3(0f, 0f, 5f), Vec3(0f, 0f, -1f))
        val t = frame.rayIntersect(ray)
        assertNotNull(t)
        assertEquals(5f, t!!, 1e-3f)
        assertTrue(frame.contains(Vec3(0f, 0f, 0f)))
        assertFalse(frame.contains(Vec3(3f, 0f, 0f)))
        assertNull(frame.rayIntersect(Ray3(Vec3(3f, 0f, 5f), Vec3(0f, 0f, -1f))))

        val exit = PortalFrame(origin = Vec3(10f, 0f, 0f), width = 4f, height = 4f)
        val portal = PortalLink("p1", frame, targetSceneId = "room2", exitFrame = exit)
        val hit = PortalMath.intersect(listOf(portal), ray)
        assertNotNull(hit)
        assertEquals("p1", hit!!.portal.id)
        assertEquals(5f, hit.distance, 1e-3f)

        val transition = PortalMath.transition(portal, ray)
        assertNotNull(transition)
        assertEquals("room2", transition!!.targetSceneId)
        assertVec(10f, 0f, 0f, transition.exitRay.origin)
        assertVec(0f, 0f, 1f, transition.exitRay.direction)

        // 穿过斜向 portal：局部 x 偏移映射到出口 frame
        val frame2 = PortalFrame(origin = Vec3(0f, 0f, 0f), width = 4f, height = 4f)
        val exit2 = PortalFrame(
            origin = Vec3(20f, 0f, 0f),
            right = Vec3(0f, 0f, -1f), up = Vec3.UNIT_Y, width = 4f, height = 4f
        )
        val mapped = PortalMath.mapRay(frame2, exit2, Ray3(Vec3(1f, 0.5f, 5f), Vec3(0f, 0f, -1f)))
        assertVec(20f, 0.5f, -1f, mapped.origin)
        assertVec(1f, 0f, 0f, mapped.direction)
    }
}
