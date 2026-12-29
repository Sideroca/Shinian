package com.sideroca.shinian.core.space

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** 相机可独立动画的通道：位置/缩放/旋转/俯仰/偏航可并行组合。 */
enum class CameraChannel { X, Y, ZOOM, ROTATION, PITCH, YAW }

data class ChannelKeyframe(
    val atMs: Long,
    val value: Float,
    val ease: CameraEase = CameraEase.LINEAR
)

/** 单通道关键帧轨道：同一时间不同通道可各走各的曲线。 */
data class CameraChannelTrack(
    val channel: CameraChannel,
    val keys: List<ChannelKeyframe>
) {
    fun sample(timeMs: Long): Float {
        val sorted = keys.sortedBy { it.atMs }
        if (sorted.isEmpty()) return 0f
        if (timeMs <= sorted.first().atMs) return sorted.first().value
        if (timeMs >= sorted.last().atMs) return sorted.last().value
        var i = 0
        while (i < sorted.size - 1 && timeMs >= sorted[i + 1].atMs) i++
        val a = sorted[i]
        val b = sorted[i + 1]
        val span = (b.atMs - a.atMs).coerceAtLeast(1L).toFloat()
        val raw = ((timeMs - a.atMs) / span).coerceIn(0f, 1f)
        val t = CameraTrackMath.ease(b.ease, raw)
        return when (channel) {
            CameraChannel.ZOOM -> CameraTrackMath.lerpZoom(a.value, b.value, t)
            CameraChannel.ROTATION -> CameraTrackMath.lerpAngle(a.value, b.value, t)
            else -> a.value + (b.value - a.value) * t
        }
    }
}

/** 轨迹类型：直线、三次贝塞尔曲线、圆弧（o→p1/p3；弧线按中心/半径/角度）。 */
sealed interface CameraPath {
    /** 返回路径 [progress 0..1] 处的世界坐标。 */
    fun pointAt(progress: Float): Vec2
}

data class LinePath(val from: Vec2, val to: Vec2) : CameraPath {
    override fun pointAt(progress: Float): Vec2 {
        val t = progress.coerceIn(0f, 1f)
        return Vec2(from.x + (to.x - from.x) * t, from.y + (to.y - from.y) * t)
    }
}

data class CubicBezierPath(
    val p0: Vec2,
    val p1: Vec2,
    val p2: Vec2,
    val p3: Vec2
) : CameraPath {
    override fun pointAt(progress: Float): Vec2 {
        val t = progress.coerceIn(0f, 1f)
        val u = 1f - t
        val x = u * u * u * p0.x + 3f * u * u * t * p1.x + 3f * u * t * t * p2.x + t * t * t * p3.x
        val y = u * u * u * p0.y + 3f * u * u * t * p1.y + 3f * u * t * t * p2.y + t * t * t * p3.y
        return Vec2(x, y)
    }
}

data class ArcPath(
    val center: Vec2,
    val radius: Float,
    val startAngleDeg: Float,
    val sweepDeg: Float
) : CameraPath {
    override fun pointAt(progress: Float): Vec2 {
        val t = progress.coerceIn(0f, 1f)
        val a = (startAngleDeg + sweepDeg * t) * PI.toFloat() / 180f
        return Vec2(center.x + cos(a) * radius, center.y + sin(a) * radius)
    }
}

/** 一段时间内沿某条路径移动 center；ease 作用于该段。 */
data class CameraPathSegment(
    val startMs: Long,
    val endMs: Long,
    val path: CameraPath,
    val ease: CameraEase = CameraEase.LINEAR
) {
    fun sample(timeMs: Long): Vec2? {
        if (endMs <= startMs) return null
        if (timeMs < startMs || timeMs > endMs) return null
        val raw = ((timeMs - startMs).toFloat() / (endMs - startMs)).coerceIn(0f, 1f)
        return path.pointAt(CameraTrackMath.ease(ease, raw))
    }
}

/**
 * 多通道镜头脚本：通道轨道可同时执行；路径段会覆盖对应时刻的 centerX/centerY。
 * 例如 X/Y 走贝塞尔路径，同时缩放轨道独立推进，旋转轨道独立缓动。
 */
data class CameraTrackScript(
    val durationMs: Long,
    val tracks: List<CameraChannelTrack> = emptyList(),
    val pathSegments: List<CameraPathSegment> = emptyList(),
    val defaultCamera: CameraState = CameraState()
) {
    fun sample(timeMs: Long): CameraState {
        val t = timeMs.coerceIn(0L, durationMs.coerceAtLeast(0L))
        var s = defaultCamera
        for (track in tracks) {
            // 空轨道不参与采样：否则 sample() 返回 0f 会把默认相机（如 zoom=1）覆盖掉。
            if (track.keys.isEmpty()) continue
            val v = track.sample(t)
            s = when (track.channel) {
                CameraChannel.X -> s.copy(centerX = v)
                CameraChannel.Y -> s.copy(centerY = v)
                CameraChannel.ZOOM -> s.copy(zoom = v.coerceAtLeast(0.0001f))
                CameraChannel.ROTATION -> s.copy(rotationDeg = v)
                CameraChannel.PITCH -> s.copy(pitchDeg = v)
                CameraChannel.YAW -> s.copy(yawDeg = v)
            }
        }
        // 路径段优先覆盖位置
        val seg = pathSegments.sortedBy { it.startMs }.firstOrNull { t >= it.startMs && t <= it.endMs }
        if (seg != null) {
            val p = seg.sample(t)
            if (p != null) s = s.copy(centerX = p.x, centerY = p.y)
        }
        return s
    }
}

internal object CameraTrackMath {
    fun ease(kind: CameraEase, t: Float): Float = when (kind) {
        CameraEase.LINEAR -> t
        CameraEase.EASE_IN_OUT -> t * t * (3f - 2f * t)
        CameraEase.EASE_OUT_CUBIC -> 1f - (1f - t).pow(3)
    }

    fun lerpZoom(a: Float, b: Float, t: Float): Float {
        val za = a.coerceAtLeast(0.0001f)
        val zb = b.coerceAtLeast(0.0001f)
        return (za * (zb / za).pow(t)).coerceAtLeast(0.0001f)
    }

    fun lerpAngle(a: Float, b: Float, t: Float): Float {
        var d = (b - a) % 360f
        if (d > 180f) d -= 360f
        if (d < -180f) d += 360f
        return (((a + d * t) % 360f) + 360f) % 360f
    }
}
