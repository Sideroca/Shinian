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
class InfinityMotionSpecTest {

    @Test
    fun defaultUsesOriginalSpinAndLean() {
        val spec = InfinityMotionSpec.DEFAULT
        assertEquals(-36f, spec.spinDegPerSec, 1e-4f)
        // 停稳帧 5416 处 lean 回到 0
        assertEquals(0f, InfinityMotion.originalLeanDeg(5416f), 1e-4f)
        // 原片窗口：j=64 中心附近 ≈1，j=0 ≈0
        assertTrue(InfinityMotion.originalLeanWindow(64) > 0.5f)
        assertTrue(InfinityMotion.originalLeanWindow(0) < 1e-4f)
        // 5168 帧附近 lean 不是 0（入场）
        assertTrue(kotlin.math.abs(InfinityMotion.originalLeanDeg(5360f)) > 1f)
    }

    @Test
    fun spinAngleAndRotationFollowSpec() {
        val slot = InfinitySlot3D(
            0, Vec3.ZERO, Quat.IDENTITY, 46.8f, 30.8f, 0f, -36f
        )
        val spec = InfinityMotionSpec(spinEnabled = true, spinDegPerSec = -36f, leanEnabled = false)
        assertEquals(-36f, InfinityMotion.spinAngleDeg(slot, 1f, spec), 1e-4f)
        // 转 -90° 后 local Z 方向不变（绕 Z 转）
        val r = InfinityMotion.rotation(slot, 2.5f, spec) // -90°
        val z = r.rotate(Vec3.UNIT_Z)
        assertEquals(1f, z.z, 1e-4f)
        val x = r.rotate(Vec3.UNIT_X)
        assertEquals(0f, x.x, 1e-3f)
    }

    @Test
    fun specJsonRoundTripAndClamp() {
        val s = InfinityMotionSpec(spinDegPerSec = -36f, spinPhaseOffsetDeg = 20f, leanScale = 0.5f,
            floatEnabled = true, floatAmplitudeDeg = 3f, trajectoryKind = "figure8").normalized()
        val json = s.toJson().toString()
        val back = InfinityMotionSpec.parse(json)
        assertNotNull(back)
        assertEquals(s.spinDegPerSec, back!!.spinDegPerSec, 1e-3f)
        assertEquals(s.spinPhaseOffsetDeg, back.spinPhaseOffsetDeg, 1e-3f)
        assertEquals(s.leanScale, back.leanScale, 1e-3f)
        assertEquals("figure8", back.trajectoryKind)
        assertTrue(InfinityMotionSpec(spinDegPerSec = 9999f).normalized().spinDegPerSec <= 720f)
    }
}
