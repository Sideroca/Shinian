package com.sideroca.shinian.core.scene

import kotlin.math.abs

/**
 * 双指旋转防误触门限：
 * 双指缩放（两指距离变化）时，手指角度常有几度的自然抖动；如果不加门限，画布会跟着轻微转来转去。
 * 累计转角超过 [thresholdDeg]（默认 12°）才激活旋转，激活这一帧只应用超出门限的余量（避免跳变），
 * 激活后后续角度增量正常跟手旋转。松手/重新落第二指时 reset。
 */
class PinchRotationGate(private val thresholdDeg: Float = 12f) {
    private var accumulatedDeg = 0f
    private var active = false

    val isActive: Boolean get() = active

    fun reset() {
        accumulatedDeg = 0f
        active = false
    }

    /** 输入本帧归一化后的角度增量（度），返回实际应施加到画布上的旋转增量。 */
    fun accept(deltaDeg: Float): Float {
        if (active) return deltaDeg
        accumulatedDeg += deltaDeg
        if (abs(accumulatedDeg) >= thresholdDeg) {
            active = true
            val sign = if (accumulatedDeg >= 0f) 1f else -1f
            val excess = accumulatedDeg - sign * thresholdDeg
            accumulatedDeg = 0f
            return excess
        }
        return 0f
    }
}
