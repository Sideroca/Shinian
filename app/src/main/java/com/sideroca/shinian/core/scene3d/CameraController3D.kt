package com.sideroca.shinian.core.scene3d

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * 纯 JVM 相机控制器：lookAt/orbit/pan/dolly 与平滑插值。
 * 不修改传入的 Camera3D，全部返回新值；矩阵仍由 Camera3D.viewMatrix/projectionMatrix 提供。
 */
object CameraController3D {

    fun lookAt(camera: Camera3D, target: Vec3, up: Vec3 = camera.up): Camera3D =
        camera.copy(target = target, up = up)

    /** 从指定位置看向目标（其余参数取自 template）。 */
    fun lookAt(
        position: Vec3,
        target: Vec3,
        up: Vec3 = Vec3.UNIT_Y,
        template: Camera3D = Camera3D()
    ): Camera3D = template.copy(position = position, target = target, up = up)

    /** 绕轴旋转向量（Rodrigues，角度为度）。 */
    fun rotateAroundAxis(axis: Vec3, deg: Float, v: Vec3): Vec3 {
        val k = axis.normalized()
        if (k.isZero()) return v
        val r = Math.toRadians(deg.toDouble())
        val c = cos(r).toFloat()
        val s = sin(r).toFloat()
        return v * c + k.cross(v) * s + k * (k.dot(v) * (1f - c))
    }

    /**
     * 环绕观察：保持到 pivot 的距离；yaw 绕世界 Y，pitch 绕相机 right 轴（正值抬高相机），
     * pitch 限制在 ±maxPitchDeg，防止翻过头顶。
     */
    fun orbit(
        camera: Camera3D,
        deltaYawDeg: Float,
        deltaPitchDeg: Float,
        pivot: Vec3 = camera.target,
        maxPitchDeg: Float = 89f
    ): Camera3D {
        val offset = camera.position - pivot
        val len = offset.length()
        if (len < 1e-5f) return camera
        // 球坐标：yaw 绕世界 Y（从 +Z 起算），pitch 为水平面仰角；累积后统一夹紧防翻过头顶
        val curYaw = kotlin.math.atan2(offset.x, offset.z)
        val curPitch = asin((offset.y / len).coerceIn(-1f, 1f).toDouble())
        val maxPitch = Math.toRadians(maxPitchDeg.coerceIn(1f, 89f).toDouble())
        val newYaw = curYaw + Math.toRadians(deltaYawDeg.toDouble())
        val newPitch = (curPitch + Math.toRadians(deltaPitchDeg.toDouble()))
            .coerceIn(-maxPitch, maxPitch)
        val cosPitch = cos(newPitch).toFloat()
        val newOffset = Vec3(
            len * cosPitch * sin(newYaw).toFloat(),
            len * sin(newPitch).toFloat(),
            len * cosPitch * cos(newYaw).toFloat()
        )
        return camera.copy(position = pivot + newOffset, target = pivot)
    }

    /** 按相机 right/up 轴平移世界单位（position 与 target 同步移动）。 */
    fun pan(camera: Camera3D, deltaRight: Float, deltaUp: Float): Camera3D {
        val b = camera.basis()
        val move = b.right * deltaRight + b.up * deltaUp
        return camera.copy(position = camera.position + move, target = camera.target + move)
    }

    /** 按屏幕像素平移（dx 向右、dy 向下）；按目标距离处的可见世界高度换算，透视/正交通用。 */
    fun panScreen(camera: Camera3D, dxPx: Float, dyPx: Float): Camera3D {
        val dist = (camera.target - camera.position).length().coerceAtLeast(1e-4f)
        val worldHeight = when (camera.mode) {
            ProjectionMode.PERSPECTIVE -> {
                val fov = camera.fovYDeg.coerceIn(1f, 179f)
                2f * dist * tan(Math.toRadians(fov * 0.5).toDouble()).toFloat()
            }
            ProjectionMode.ORTHOGRAPHIC -> camera.orthoHeight.coerceAtLeast(1e-4f)
        }
        val worldPerPx = worldHeight / camera.viewport.height.coerceAtLeast(1e-4f)
        return pan(camera, dxPx * worldPerPx, -dyPx * worldPerPx)
    }

    /** 沿视线前后移动：delta > 0 靠近目标（dolly in），距离夹在 [minDistance,maxDistance]。 */
    fun dolly(
        camera: Camera3D,
        delta: Float,
        minDistance: Float = 0.05f,
        maxDistance: Float = 1_000_000f
    ): Camera3D {
        val offset = camera.target - camera.position
        val dist = offset.length()
        if (dist < 1e-5f) return camera
        val dir = offset / dist
        val newDist = (dist - delta).coerceIn(minDistance.coerceAtLeast(1e-4f), maxDistance.coerceAtLeast(minDistance + 1e-4f))
        return camera.copy(position = camera.target - dir * newDist)
    }

    /** 按比例 dolly：factor>1 拉远、<1 拉近。 */
    fun dollyByFactor(camera: Camera3D, factor: Float, minDistance: Float = 0.05f, maxDistance: Float = 1_000_000f): Camera3D {
        val dist = (camera.target - camera.position).length()
        if (dist < 1e-5f) return camera
        val newDist = (dist * factor.coerceAtLeast(1e-4f)).coerceIn(minDistance.coerceAtLeast(1e-4f), maxDistance.coerceAtLeast(minDistance + 1e-4f))
        return dolly(camera, dist - newDist, minDistance, maxDistance)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
    private fun lerp(a: Vec3, b: Vec3, t: Float): Vec3 = Vec3(lerp(a.x, b.x, t), lerp(a.y, b.y, t), lerp(a.z, b.z, t))

    /** 相机线性插值（位置/target/up/fov/near/far/orthoHeight）；t 夹在 0..1。 */
    fun interpolate(a: Camera3D, b: Camera3D, t: Float): Camera3D {
        val k = t.coerceIn(0f, 1f)
        return a.copy(
            position = lerp(a.position, b.position, k),
            target = lerp(a.target, b.target, k),
            up = lerp(a.up, b.up, k).normalizedOr(a.up),
            fovYDeg = lerp(a.fovYDeg, b.fovYDeg, k),
            near = lerp(a.near, b.near, k),
            far = lerp(a.far, b.far, k),
            orthoHeight = lerp(a.orthoHeight, b.orthoHeight, k)
        )
    }

    fun smoothstep(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    /** 平滑插值（smoothstep 缓动）。 */
    fun interpolateSmooth(a: Camera3D, b: Camera3D, t: Float): Camera3D =
        interpolate(a, b, smoothstep(t))
}
