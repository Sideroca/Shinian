package com.sideroca.shinian

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 纯数学：翻转轴判定 / 跟手角度 / 松手阈值 / 不轻扫瞬翻。 */
class CardFlipMathTest {

    @Test
    fun axisLockPicksHorizontalOrVerticalOnlyAfterSlop() {
        assertNull(CardFlipMath.axisForDrag(10f, 5f, slopPx = 20f))
        assertEquals(CardFlipMath.Axis.Y, CardFlipMath.axisForDrag(30f, 5f, slopPx = 20f))
        assertEquals(CardFlipMath.Axis.X, CardFlipMath.axisForDrag(5f, 30f, slopPx = 20f))
        // 斜向时横向优先，避免手势中途跳轴
        assertEquals(CardFlipMath.Axis.Y, CardFlipMath.axisForDrag(25f, 24f, slopPx = 20f))
        assertEquals(CardFlipMath.Axis.X, CardFlipMath.axisForDrag(24f, 25f, slopPx = 20f))
        assertEquals(CardFlipMath.Axis.Y, CardFlipMath.axisForDrag(20f, 0f, slopPx = 20f))
    }

    @Test
    fun dragProgressMapsLinearlyAndClampsToFullFlip() {
        assertEquals(0f, CardFlipMath.progressForDelta(0f, 200f), 0.0001f)
        assertEquals(0.5f, CardFlipMath.progressForDelta(100f, 200f), 0.0001f)
        assertEquals(-0.5f, CardFlipMath.progressForDelta(-100f, 200f), 0.0001f)
        assertEquals(1f, CardFlipMath.progressForDelta(999f, 200f), 0.0001f)
        assertEquals(-1f, CardFlipMath.progressForDelta(-999f, 200f), 0.0001f)
        assertEquals(0f, CardFlipMath.progressForDelta(100f, 0f), 0.0001f)
    }

    @Test
    fun angleIsProgressTimes180AndClamped() {
        assertEquals(0f, CardFlipMath.angleForProgress(0f), 0.0001f)
        assertEquals(90f, CardFlipMath.angleForProgress(0.5f), 0.0001f)
        assertEquals(-90f, CardFlipMath.angleForProgress(-0.5f), 0.0001f)
        assertEquals(180f, CardFlipMath.angleForProgress(1f), 0.0001f)
        assertEquals(-180f, CardFlipMath.angleForProgress(-1f), 0.0001f)
        assertEquals(180f, CardFlipMath.angleForProgress(9f), 0.0001f)
        assertEquals(-180f, CardFlipMath.angleForProgress(-9f), 0.0001f)
    }

    @Test
    fun releaseBelowThresholdStaysOnCurrentFaceAndAtThresholdFlips() {
        // 轻扫/拖不到一半：回当前面；没有速度参数，所以不会瞬翻
        assertEquals(0f, CardFlipMath.snapTarget(0f), 0.0001f)
        assertEquals(0f, CardFlipMath.snapTarget(0.49f), 0.0001f)
        assertEquals(0f, CardFlipMath.snapTarget(-0.49f), 0.0001f)
        // 拖过一半：吸附到另一面
        assertEquals(1f, CardFlipMath.snapTarget(0.5f), 0.0001f)
        assertEquals(-1f, CardFlipMath.snapTarget(-0.5f), 0.0001f)
        assertEquals(1f, CardFlipMath.snapTarget(0.9f), 0.0001f)
        assertEquals(-1f, CardFlipMath.snapTarget(-0.9f), 0.0001f)
    }

    @Test
    fun oppositeFaceShowsOnlyPastQuarterTurn() {
        assertTrue(!CardFlipMath.shouldShowOppositeFace(0f))
        assertTrue(!CardFlipMath.shouldShowOppositeFace(0.49f))
        assertTrue(CardFlipMath.shouldShowOppositeFace(0.5f))
        assertTrue(CardFlipMath.shouldShowOppositeFace(-0.5f))
        assertTrue(CardFlipMath.shouldShowOppositeFace(1f))
    }

    @Test
    fun flipSpanIsClampedBetween72dpAnd150dp() {
        val d = 3f
        assertEquals(72f * d, CardFlipMath.flipSpanPx(10f, d), 0.01f)
        assertEquals(150f * d, CardFlipMath.flipSpanPx(5000f, d), 0.01f)
        val normal = CardFlipMath.flipSpanPx(138f * d, d)
        assertEquals(138f * d * 0.9f, normal, 0.01f)
    }

    @Test
    fun settleDurationAndCameraDistanceArePositiveAndMonotonic() {
        assertTrue(CardFlipMath.settleDurationMs(0f) > 0)
        assertTrue(CardFlipMath.settleDurationMs(1f) > CardFlipMath.settleDurationMs(0f))
        assertTrue(CardFlipMath.cameraDistancePx(0, 0) > 0f)
        assertEquals(
            CardFlipMath.cameraDistancePx(300, 138),
            8f * 300f,
            0.001f
        )
        assertNotNull(CardFlipMath.Axis.NONE)
    }

    @Test
    fun axisVelocityMapsVerticalToXAxisAndHorizontalToYAxis() {
        assertEquals(500f, CardFlipMath.axisVelocity(120f, 500f, CardFlipMath.Axis.X), 0.001f)
        assertEquals(120f, CardFlipMath.axisVelocity(120f, 500f, CardFlipMath.Axis.Y), 0.001f)
        assertEquals(0f, CardFlipMath.axisVelocity(120f, 500f, CardFlipMath.Axis.NONE), 0.001f)
    }

    @Test
    fun inertiaAngularVelocityScalesWithVelocitySpanAndStrength() {
        // 400 px/s 划过 200px 的翻面距离 = 2 次/秒 = 360 deg/s（50 强度 = 1x）
        assertEquals(360f, CardFlipMath.inertiaAngularVelocityDegPerSec(400f, 200f, 50, true), 0.01f)
        assertEquals(720f, CardFlipMath.inertiaAngularVelocityDegPerSec(400f, 200f, 100, true), 0.01f)
        assertEquals(180f, CardFlipMath.inertiaAngularVelocityDegPerSec(400f, 200f, 25, true), 0.01f)
        assertEquals(-360f, CardFlipMath.inertiaAngularVelocityDegPerSec(-400f, 200f, 50, true), 0.01f)
        // 关闭 / 强度 0 / span<=0 都不产生惯性角速度
        assertEquals(0f, CardFlipMath.inertiaAngularVelocityDegPerSec(4000f, 200f, 50, false), 0.001f)
        assertEquals(0f, CardFlipMath.inertiaAngularVelocityDegPerSec(4000f, 200f, 0, true), 0.001f)
        assertEquals(0f, CardFlipMath.inertiaAngularVelocityDegPerSec(4000f, 0f, 50, true), 0.001f)
        // 上限夹取
        assertEquals(
            CardFlipMath.MAX_INERTIA_ANGULAR_VELOCITY,
            CardFlipMath.inertiaAngularVelocityDegPerSec(100000f, 100f, 100, true),
            0.01f
        )
    }

    @Test
    fun inertiaRequiresVelocityAboveThreshold() {
        assertTrue(!CardFlipMath.shouldUseInertia(0f))
        assertTrue(!CardFlipMath.shouldUseInertia(179.9f))
        assertTrue(!CardFlipMath.shouldUseInertia(-179.9f))
        assertTrue(CardFlipMath.shouldUseInertia(180f))
        assertTrue(CardFlipMath.shouldUseInertia(-180f))
        assertTrue(CardFlipMath.shouldUseInertia(900f))
        // 没有速度（旧轻扫）不能用惯性瞬翻
        assertTrue(!CardFlipMath.shouldUseInertia(
            CardFlipMath.inertiaAngularVelocityDegPerSec(0f, 200f, 100, true)
        ))
    }

    @Test
    fun inertiaDeltaAndFinalTotalAngleSupportMultipleTurnsAndParity() {
        assertEquals(360f, CardFlipMath.inertiaDeltaDeg(720f), 0.01f)
        // 从 54° 开始，900 deg/s × 0.5s = 450° -> 累计 504°，吸附最近的 540°（3×180 奇数 = 背面）
        val totalA = CardFlipMath.inertiaFinalTotalAngleDeg(54f, 900f)
        assertEquals(540f, totalA, 0.01f)
        assertTrue(CardFlipMath.snappedFaceIsBack(totalA))
        // 从 234° 开始，+450° = 684° -> 吸附 720°（4×180 偶数 = 正面），跨多圈
        val totalB = CardFlipMath.inertiaFinalTotalAngleDeg(234f, 900f)
        assertEquals(720f, totalB, 0.01f)
        assertTrue(!CardFlipMath.snappedFaceIsBack(totalB))
        // 负方向多圈：从 27° 开始，-450° = -423° -> 吸附 -360°（偶数 = 正面）
        val totalC = CardFlipMath.inertiaFinalTotalAngleDeg(27f, -900f)
        assertEquals(-360f, totalC, 0.01f)
        assertTrue(!CardFlipMath.snappedFaceIsBack(totalC))
        // 面奇偶在正负多圈都一致
        assertTrue(!CardFlipMath.snappedFaceIsBack(0f))
        assertTrue(CardFlipMath.snappedFaceIsBack(180f))
        assertTrue(!CardFlipMath.snappedFaceIsBack(360f))
        assertTrue(CardFlipMath.snappedFaceIsBack(540f))
        assertTrue(!CardFlipMath.snappedFaceIsBack(720f))
        assertTrue(CardFlipMath.snappedFaceIsBack(-180f))
        assertTrue(!CardFlipMath.snappedFaceIsBack(-360f))
        assertTrue(CardFlipMath.snappedFaceIsBack(-540f))
    }

    @Test
    fun inertiaDurationGrowsWithTurnsAndStaysBounded() {
        assertTrue(CardFlipMath.inertiaDurationMs(0f) >= 220L)
        assertTrue(CardFlipMath.inertiaDurationMs(540f) > CardFlipMath.inertiaDurationMs(180f))
        assertTrue(CardFlipMath.inertiaDurationMs(99999f) <= 1200L)
    }
}
