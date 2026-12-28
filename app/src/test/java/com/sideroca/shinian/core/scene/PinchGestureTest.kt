package com.sideroca.shinian.core.scene

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinchGestureTest {
    @Test
    fun smallAngleJitterDoesNotRotateCanvas() {
        val gate = PinchRotationGate(12f)
        // 双指缩放时轻微歪斜 2°、-1.5°、3°… 都不应该转动画布
        assertEquals(0f, gate.accept(2f), 0.001f)
        assertEquals(0f, gate.accept(-1.5f), 0.001f)
        assertEquals(0f, gate.accept(3f), 0.001f)
        assertFalse(gate.isActive)
    }

    @Test
    fun deliberateTwistActivatesAfterThresholdWithoutJump() {
        val gate = PinchRotationGate(12f)
        // 累计到 15°：先输出超过门限的 3°，不是一下输出 15°
        assertEquals(0f, gate.accept(7f), 0.001f)
        assertEquals(0f, gate.accept(5f), 0.001f)
        assertEquals(3f, gate.accept(3f), 0.001f)
        assertTrue(gate.isActive)
        // 激活后正常跟手
        assertEquals(4f, gate.accept(4f), 0.001f)
        assertEquals(-2f, gate.accept(-2f), 0.001f)
    }

    @Test
    fun resetClearsGateForNextGesture() {
        val gate = PinchRotationGate(12f)
        gate.accept(15f)
        assertTrue(gate.isActive)
        gate.reset()
        assertFalse(gate.isActive)
        assertEquals(0f, gate.accept(5f), 0.001f)
    }
}
