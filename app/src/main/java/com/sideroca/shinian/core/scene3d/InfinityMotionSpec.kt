package com.sideroca.shinian.core.scene3d

import org.json.JSONObject

/**
 * ∞ 盒子阵列的「运动规律」参数（纯 JVM 数据，可 JSON 化给前端/设置页调）。
 *
 * 默认值 = RhineLabFilm 原片（scripts/film/helical.py）：
 *   spin_angle(u,f) = phase[j] − (f−5410) * 360/250 + crane[f][7] + lean(f)*窗口(j)
 *   lean(f) = −59 +29·smooth(5349,5363) −8·smooth(5364,5374) +40·smooth(5375,5384) −2·smooth(5384,5399)
 *   25fps → −36°/s；lean 只作用在 j∈[54,73] ∪ [105,123]，停稳后为 0。
 */
data class InfinityMotionSpec(
    /** 自转开关 */
    val spinEnabled: Boolean = true,
    /** 自转角速度（度/秒）；原片 −360°/250 帧 @25fps = −36 */
    val spinDegPerSec: Float = -36f,
    /** 全体相位偏移（度） */
    val spinPhaseOffsetDeg: Float = 0f,
    /** 原片 lean（入场“倾身”）开关与倍率 */
    val leanEnabled: Boolean = true,
    val leanScale: Float = 1f,
    /** 轻微呼吸（正弦，可选） */
    val floatEnabled: Boolean = false,
    val floatAmplitudeDeg: Float = 2f,
    val floatPeriodSec: Float = 8f,
    /** 预设轨迹：none / flow-infinity / figure8 / circle */
    val trajectoryKind: String = "none",
    val trajectorySpeed: Float = 1f,
    val trajectoryAmplitude: Float = 1f,
    /** 单位换算（位置/尺寸的 unitScale） */
    val unitScale: Float = 1f
) {
    fun normalized(): InfinityMotionSpec = copy(
        spinDegPerSec = spinDegPerSec.coerceIn(-720f, 720f),
        spinPhaseOffsetDeg = ((spinPhaseOffsetDeg % 360f) + 360f) % 360f,
        leanScale = leanScale.coerceIn(0f, 4f),
        floatAmplitudeDeg = floatAmplitudeDeg.coerceIn(0f, 30f),
        floatPeriodSec = floatPeriodSec.coerceIn(0.5f, 120f),
        trajectorySpeed = trajectorySpeed.coerceIn(0f, 10f),
        trajectoryAmplitude = trajectoryAmplitude.coerceIn(0f, 10f),
        unitScale = unitScale.coerceIn(0.001f, 1000f)
    )

    fun toJson(): JSONObject = JSONObject().apply {
        put("spinEnabled", spinEnabled)
        put("spinDegPerSec", spinDegPerSec.toDouble())
        put("spinPhaseOffsetDeg", spinPhaseOffsetDeg.toDouble())
        put("leanEnabled", leanEnabled)
        put("leanScale", leanScale.toDouble())
        put("floatEnabled", floatEnabled)
        put("floatAmplitudeDeg", floatAmplitudeDeg.toDouble())
        put("floatPeriodSec", floatPeriodSec.toDouble())
        put("trajectoryKind", trajectoryKind)
        put("trajectorySpeed", trajectorySpeed.toDouble())
        put("trajectoryAmplitude", trajectoryAmplitude.toDouble())
        put("unitScale", unitScale.toDouble())
    }

    companion object {
        val DEFAULT = InfinityMotionSpec()

        fun parse(json: String?): InfinityMotionSpec? {
            if (json.isNullOrBlank()) return null
            return try {
                val o = JSONObject(json)
                InfinityMotionSpec(
                    spinEnabled = o.optBoolean("spinEnabled", true),
                    spinDegPerSec = o.optDouble("spinDegPerSec", -36.0).toFloat(),
                    spinPhaseOffsetDeg = o.optDouble("spinPhaseOffsetDeg", 0.0).toFloat(),
                    leanEnabled = o.optBoolean("leanEnabled", true),
                    leanScale = o.optDouble("leanScale", 1.0).toFloat(),
                    floatEnabled = o.optBoolean("floatEnabled", false),
                    floatAmplitudeDeg = o.optDouble("floatAmplitudeDeg", 2.0).toFloat(),
                    floatPeriodSec = o.optDouble("floatPeriodSec", 8.0).toFloat(),
                    trajectoryKind = o.optString("trajectoryKind", "none"),
                    trajectorySpeed = o.optDouble("trajectorySpeed", 1.0).toFloat(),
                    trajectoryAmplitude = o.optDouble("trajectoryAmplitude", 1.0).toFloat(),
                    unitScale = o.optDouble("unitScale", 1.0).toFloat()
                ).normalized()
            } catch (_: Throwable) {
                null
            }
        }
    }
}

/** 原片 lean 曲线的分段缓动：smooth(f, from, to)。 */
internal fun smoothStep(f: Float, from: Float, to: Float): Float {
    val t = ((f - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * t * (10f + t * (-15f + 6f * t))
}

/** ∞ 盒子「运动规律」的求值（纯 JVM）。 */
object InfinityMotion {
    const val ORIGINAL_FPS = 25f
    const val ORIGINAL_SPIN_PERIOD_FRAMES = 250f
    const val ORIGINAL_LEAN_RANGE_A_START = 54
    const val ORIGINAL_LEAN_RANGE_A_END = 73
    const val ORIGINAL_LEAN_RANGE_B_START = 105
    const val ORIGINAL_LEAN_RANGE_B_END = 123

    /** 原片 lean(f)（度）：f 是片子的帧号；停稳后 = 0。 */
    fun originalLeanDeg(frame: Float): Float =
        -59f + 29f * smoothStep(frame, 5349f, 5363f) -
            8f * smoothStep(frame, 5364f, 5374f) +
            40f * smoothStep(frame, 5375f, 5384f) -
            2f * smoothStep(frame, 5384f, 5399f)

    /** 原片里 lean 只作用在这两个 j 区间（用 smooth 边界的窗口）。 */
    fun originalLeanWindow(index: Int): Float {
        fun s(a: Int, b: Int) = smoothStep(index.toFloat(), a.toFloat(), b.toFloat())
        return s(ORIGINAL_LEAN_RANGE_A_START, ORIGINAL_LEAN_RANGE_A_END) *
            (1f - s(ORIGINAL_LEAN_RANGE_B_START, ORIGINAL_LEAN_RANGE_B_END))
    }

    /**
     * 某槽在 timeSec 时的自转角（度）：phase[j] + offset + spin*t + lean*窗口。
     * lean 使用原片 5342..5416 的归一化时间（若 timeSec 是秒，则 frame = 5342 + t*25）。
     */
    fun spinAngleDeg(slot: InfinitySlot3D, timeSec: Float, spec: InfinityMotionSpec): Float {
        var a = slot.phaseDeg + spec.spinPhaseOffsetDeg
        if (spec.spinEnabled) a += spec.spinDegPerSec * timeSec
        if (spec.leanEnabled && spec.leanScale != 0f) {
            val frame = 5342f + timeSec * ORIGINAL_FPS
            a += originalLeanDeg(frame) * originalLeanWindow(slot.index) * spec.leanScale
        }
        if (spec.floatEnabled) {
            val period = spec.floatPeriodSec.coerceAtLeast(0.01f)
            val ph = 2f * Math.PI.toFloat() * timeSec / period + slot.index * 0.37f
            a += spec.floatAmplitudeDeg * kotlin.math.sin(ph)
        }
        return a
    }

    /** 自转四元数：slot.rotation * 绕 local Z（tangent 轴）转 spin 度。 */
    fun rotation(slot: InfinitySlot3D, timeSec: Float, spec: InfinityMotionSpec): Quat =
        (slot.rotation * Quat.fromAxisAngle(Vec3.UNIT_Z, spinAngleDeg(slot, timeSec, spec))).normalized()
}
