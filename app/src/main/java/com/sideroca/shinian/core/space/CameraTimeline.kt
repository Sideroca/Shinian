package com.sideroca.shinian.core.space

import kotlin.math.pow

enum class CameraEase { LINEAR, EASE_IN_OUT, EASE_OUT_CUBIC }

/** 一个关键帧：到达该帧使用 ease（作用于前一段到这一段的插值）。 */
data class CameraKeyframe(
    val atMs: Long,
    val camera: CameraState,
    val ease: CameraEase = CameraEase.LINEAR
)

/** 镜头脚本时间线（纯数据；后续 AI 运镜 JSON 解析/播放都走这里）。 */
data class CameraScript(
    val durationMs: Long,
    val keyframes: List<CameraKeyframe>
) {
    init {
        require(durationMs >= 0L) { "durationMs must >= 0" }
    }
}

object CameraTimeline {
    fun evaluate(script: CameraScript, timeMs: Long): CameraState {
        val frames = script.keyframes.sortedBy { it.atMs }
        if (frames.isEmpty()) return CameraState()
        if (timeMs <= frames.first().atMs) return frames.first().camera
        if (timeMs >= frames.last().atMs) return frames.last().camera
        var i = 0
        while (i < frames.size - 1 && timeMs >= frames[i + 1].atMs) i++
        val a = frames[i]
        val b = frames[i + 1]
        val span = (b.atMs - a.atMs).coerceAtLeast(1L).toFloat()
        val raw = ((timeMs - a.atMs) / span).coerceIn(0f, 1f)
        val u = ease(b.ease, raw)
        return CameraState(
            centerX = lerp(a.camera.centerX, b.camera.centerX, u),
            centerY = lerp(a.camera.centerY, b.camera.centerY, u),
            zoom = lerpZoom(a.camera.zoom, b.camera.zoom, u),
            rotationDeg = lerpAngle(a.camera.rotationDeg, b.camera.rotationDeg, u),
            pitchDeg = lerp(a.camera.pitchDeg, b.camera.pitchDeg, u),
            yawDeg = lerp(a.camera.yawDeg, b.camera.yawDeg, u)
        )
    }

    private fun ease(kind: CameraEase, t: Float): Float = when (kind) {
        CameraEase.LINEAR -> t
        CameraEase.EASE_IN_OUT -> t * t * (3f - 2f * t)
        CameraEase.EASE_OUT_CUBIC -> 1f - (1f - t).pow(3)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun lerpZoom(a: Float, b: Float, t: Float): Float {
        val za = a.coerceAtLeast(0.0001f)
        val zb = b.coerceAtLeast(0.0001f)
        // 对数插值让缩放观感更均匀
        return (za * (zb / za).pow(t)).coerceAtLeast(0.0001f)
    }

    private fun lerpAngle(a: Float, b: Float, t: Float): Float {
        var d = (b - a) % 360f
        if (d > 180f) d -= 360f
        if (d < -180f) d += 360f
        return (((a + d * t) % 360f) + 360f) % 360f
    }
}
