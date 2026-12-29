package com.sideroca.shinian.core.scene3d

import kotlin.math.abs
import kotlin.math.tan

enum class ProjectionMode { PERSPECTIVE, ORTHOGRAPHIC }

data class Viewport3D(val width: Float = 1000f, val height: Float = 1000f) {
    val aspect: Float get() = if (abs(height) > 1e-6f) width / height else 1f
}

/** 相机正交基（都指向世界空间；forward 是相机看向的方向，view 空间里 -Z 前方）。 */
data class CameraBasis(val right: Vec3, val up: Vec3, val forward: Vec3)

/**
 * 投影后的点：
 * - screen：视口像素坐标（左上原点，y 向下）；
 * - ndc：标准设备坐标（x/y/z 均 [-1,1] 在视锥内，z 近=-1 远=+1）；
 * - viewDepth：沿相机 forward 的正距离；
 * - inFrustum：是否处于 near/far 与视口 [-1,1] 内（project 仍会返回视口外但前方的投影）。
 */
data class ProjectedPoint(
    val screen: Vec2,
    val ndc: Vec3,
    val viewDepth: Float,
    val inFront: Boolean,
    val inFrustum: Boolean
)

/**
 * 纯数学 3D 相机：世界坐标 ↔ 相机坐标 ↔ 屏幕坐标 + 屏幕射线反求。
 * 约定右手系；相机在 position 看向 target，up 为世界上方向；默认透视垂直 fov。
 */
data class Camera3D(
    val position: Vec3 = Vec3(0f, 0f, 5f),
    val target: Vec3 = Vec3.ZERO,
    val up: Vec3 = Vec3.UNIT_Y,
    val mode: ProjectionMode = ProjectionMode.PERSPECTIVE,
    val fovYDeg: Float = 60f,
    val near: Float = 0.1f,
    val far: Float = 100f,
    /** 正交模式的垂直可见世界高度。 */
    val orthoHeight: Float = 10f,
    val viewport: Viewport3D = Viewport3D()
) {
    fun basis(): CameraBasis {
        val f = (target - position).normalizedOr(Vec3(0f, 0f, -1f))
        var r = f.cross(up).normalizedOr(Vec3.ZERO)
        if (r.isZero()) r = f.cross(Vec3(0f, 0f, 1f)).normalizedOr(Vec3.UNIT_X)
        val u = r.cross(f).normalizedOr(Vec3.UNIT_Y)
        return CameraBasis(right = r, up = u, forward = f)
    }

    /** 世界 → 相机空间：x=右、y=上、z 朝屏幕外（看向的方向为 -Z）。 */
    fun viewMatrix(): Mat4 {
        val b = basis()
        val p = position
        // rows = [right; up; -forward]，平移部分为点积取负
        return Mat4(floatArrayOf(
            b.right.x, b.right.y, b.right.z, -b.right.dot(p),
            b.up.x, b.up.y, b.up.z, -b.up.dot(p),
            -b.forward.x, -b.forward.y, -b.forward.z, b.forward.dot(p),
            0f, 0f, 0f, 1f
        ))
    }

    /** 相机空间 → clip/NDC。透视做透视除法；正交 w=1。 */
    fun projectionMatrix(): Mat4 {
        val aspect = viewport.aspect.coerceAtLeast(1e-4f)
        val n = near.coerceAtLeast(1e-4f)
        val f = far.coerceAtLeast(n + 1e-4f)
        return when (mode) {
            ProjectionMode.PERSPECTIVE -> {
                val fov = fovYDeg.coerceIn(1f, 179f)
                val scale = 1f / tan(Math.toRadians(fov * 0.5).toDouble()).toFloat()
                Mat4(floatArrayOf(
                    scale / aspect, 0f, 0f, 0f,
                    0f, scale, 0f, 0f,
                    0f, 0f, (f + n) / (n - f), 2f * f * n / (n - f),
                    0f, 0f, -1f, 0f
                ))
            }
            ProjectionMode.ORTHOGRAPHIC -> {
                val halfH = (orthoHeight.coerceAtLeast(1e-4f)) * 0.5f
                val halfW = halfH * aspect
                Mat4(floatArrayOf(
                    1f / halfW, 0f, 0f, 0f,
                    0f, 1f / halfH, 0f, 0f,
                    0f, 0f, -2f / (f - n), -(f + n) / (f - n),
                    0f, 0f, 0f, 1f
                ))
            }
        }
    }

    fun viewProjectionMatrix(): Mat4 = projectionMatrix() * viewMatrix()

    /**
     * 世界点 → 屏幕点。相机后方（view 深度 <= 0）返回 null；
     * 视锥外用 inFrustum=false 标出，但仍返回投影坐标（便于裁剪/调试）。
     */
    fun project(world: Vec3): ProjectedPoint? {
        val view = viewMatrix().mapPoint(world)
        val depth = -view.z
        if (depth <= 0f) return null
        val clip = viewProjectionMatrix().transform(Vec4(world.x, world.y, world.z, 1f))
        if (abs(clip.w) < 1e-7f) return null
        val ndc = Vec3(clip.x / clip.w, clip.y / clip.w, clip.z / clip.w)
        val screen = Vec2(
            (ndc.x + 1f) * 0.5f * viewport.width,
            (1f - ndc.y) * 0.5f * viewport.height
        )
        val inFrustum = depth >= near && depth <= far &&
            ndc.x >= -1f && ndc.x <= 1f && ndc.y >= -1f && ndc.y <= 1f
        return ProjectedPoint(screen, ndc, depth, true, inFrustum)
    }

    /** 屏幕点 → 世界射线（严格逆变换）：透视从相机出发，正交从近平面出发、方向 forward。 */
    fun screenRay(screen: Vec2): Ray3 {
        val nx = (screen.x / viewport.width.coerceAtLeast(1e-4f)) * 2f - 1f
        val ny = 1f - (screen.y / viewport.height.coerceAtLeast(1e-4f)) * 2f
        val b = basis()
        return when (mode) {
            ProjectionMode.PERSPECTIVE -> {
                val tanHalf = tan(Math.toRadians(fovYDeg.coerceIn(1f, 179f) * 0.5).toDouble()).toFloat()
                val aspect = viewport.aspect.coerceAtLeast(1e-4f)
                val dx = nx * aspect * tanHalf
                val dy = ny * tanHalf
                val dir = (b.right * dx + b.up * dy + b.forward).normalized()
                Ray3(position, dir)
            }
            ProjectionMode.ORTHOGRAPHIC -> {
                val halfH = orthoHeight.coerceAtLeast(1e-4f) * 0.5f
                val halfW = halfH * viewport.aspect.coerceAtLeast(1e-4f)
                val camX = nx * halfW
                val camY = ny * halfH
                val origin = position + b.right * camX + b.up * camY + b.forward * near.coerceAtLeast(1e-4f)
                Ray3(origin, b.forward)
            }
        }
    }
}
