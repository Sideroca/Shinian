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
}
