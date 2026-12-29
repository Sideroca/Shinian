package com.sideroca.shinian.core.scene3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class QuatInfinityFieldTest {

    private fun assertVec(x: Float, y: Float, z: Float, v: Vec3, eps: Float = 1e-3f) {
        assertEquals(x, v.x, eps)
        assertEquals(y, v.y, eps)
        assertEquals(z, v.z, eps)
    }

    @Test
    fun quatEulerMatchesTransformEulerConvention() {
        val x = 23f; val y = -41f; val z = 17f
        val fromEuler = Quat.fromEulerDeg(x, y, z).toMat4()
        val fromMat = Mat4.rotationY(y) * Mat4.rotationX(x) * Mat4.rotationZ(z)
        val p = Vec3(0.3f, -1.2f, 2.1f)
        assertVec(fromMat.mapPoint(p).x, fromMat.mapPoint(p).y, fromMat.mapPoint(p).z,
            fromEuler.mapPoint(p), 1e-3f)

        val tEuler = Transform3D(position = Vec3(1f, 2f, 3f), rotationDeg = Vec3(x, y, z), scale = Vec3(2f, 2f, 2f))
        val tQuat = Transform3D(position = Vec3(1f, 2f, 3f), rotationQuat = Quat.fromEulerDeg(x, y, z), scale = Vec3(2f, 2f, 2f))
        val a = tEuler.localToWorld().mapPoint(p)
        val b = tQuat.localToWorld().mapPoint(p)
        assertVec(a.x, a.y, a.z, b, 1e-3f)
        val expectedQ = Quat.fromEulerDeg(x, y, z).normalized()
        val actualQ = tQuat.rotation().normalized()
        assertEquals(expectedQ.x, actualQ.x, 1e-4f)
        assertEquals(expectedQ.y, actualQ.y, 1e-4f)
        assertEquals(expectedQ.z, actualQ.z, 1e-4f)
        assertEquals(expectedQ.w, actualQ.w, 1e-4f)
    }

    @Test
    fun quatAxisAngleRotatesVectorAndInverseRoundTrips() {
        val q = Quat.fromAxisAngle(Vec3.UNIT_Z, 90f)
        assertVec(0f, 1f, 0f, q.rotate(Vec3(1f, 0f, 0f)))
        assertVec(1f, 0f, 0f, q.inverse().rotate(Vec3(0f, 1f, 0f)))
        val ident = q * q.inverse()
        assertTrue(ident.w > 0.999f)
        assertNotNull(Quat.fromMatrix(q.toMat4()))
    }

    @Test
    fun infinityFieldParsesSlotsAndBuildsSceneObjects() {
        val json = """{"slots":[
            {"j":0,"pos":[411.7,-0.19,0.0],"quat":[0.0,0.0,0.0,1.0],
             "size_px":[46.8,30.8],"phase":-67.9,"spin_deg_per_s":-36.0},
            {"j":1,"pos":[410.0,10.0,-10.0],"quat":[0.0,0.7071,0.0,0.7071],
             "size_px":[47.0,31.0],"phase":12.0}
        ]}"""
        val slots = InfinityField.parseSlots(json)
        assertEquals(2, slots.size)
        assertVec(411.7f, -0.19f, 0f, slots[0].position)
        assertEquals(46.8f, slots[0].widthPx, 1e-3f)
        assertEquals(-36f, slots[0].spinDegPerSec, 1e-3f)
        assertEquals(Quat.IDENTITY.w, slots[0].rotation.w, 1e-6f)

        val objs = InfinityField.toSceneObjects(slots, unitScale = 1f)
        assertEquals(2, objs.size)
        assertEquals("infinity:0", objs[0].id)
        assertEquals("infinityBox", objs[0].kind)
        assertEquals(46.8f / 5.01f, objs[0].transform.scale.x, 1e-3f)
        assertEquals(30.8f / 3.70f, objs[0].transform.scale.y, 1e-3f)
        assertEquals(slots[1].rotation, objs[1].transform.rotationQuat)
        val scene = InfinityField.toScene3D(slots)
        assertEquals(2, scene.objects.size)
    }
}
