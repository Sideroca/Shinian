package com.sideroca.shinian.core.scene3d

import kotlin.math.abs
import kotlin.math.sqrt

/** 屏幕/局部平面点（单位由调用方决定：屏幕像素、Portal 局部坐标等）。 */
data class Vec2(val x: Float, val y: Float)

/** 三维点/向量（世界坐标、相机坐标或局部坐标，含义由使用位置决定）。 */
data class Vec3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: Vec3): Vec3 = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3): Vec3 = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun unaryMinus(): Vec3 = Vec3(-x, -y, -z)
    operator fun times(s: Float): Vec3 = Vec3(x * s, y * s, z * s)
    operator fun div(s: Float): Vec3 = Vec3(x / s, y / s, z / s)

    fun dot(o: Vec3): Float = x * o.x + y * o.y + z * o.z

    fun cross(o: Vec3): Vec3 = Vec3(
        y * o.z - z * o.y,
        z * o.x - x * o.z,
        x * o.y - y * o.x
    )

    fun lengthSquared(): Float = x * x + y * y + z * z
    fun length(): Float = sqrt(lengthSquared())

    fun normalized(): Vec3 {
        val len = length()
        return if (len > 1e-8f) Vec3(x / len, y / len, z / len) else ZERO
    }

    fun normalizedOr(fallback: Vec3): Vec3 {
        val len = length()
        return if (len > 1e-8f) Vec3(x / len, y / len, z / len) else fallback
    }

    fun isZero(eps: Float = 1e-7f): Boolean =
        abs(x) <= eps && abs(y) <= eps && abs(z) <= eps

    companion object {
        val ZERO = Vec3(0f, 0f, 0f)
        val UNIT_X = Vec3(1f, 0f, 0f)
        val UNIT_Y = Vec3(0f, 1f, 0f)
        val UNIT_Z = Vec3(0f, 0f, 1f)
    }
}

/** 齐次坐标，用于矩阵/projection 透视除法。 */
data class Vec4(val x: Float, val y: Float, val z: Float, val w: Float) {
    fun xyz(): Vec3 = Vec3(x, y, z)
}

/** 射线：origin + t * direction（t>0 为前方）。 */
data class Ray3(val origin: Vec3, val direction: Vec3) {
    fun pointAt(t: Float): Vec3 = origin + direction * t
    fun normalized(): Ray3 = Ray3(origin, direction.normalized())
}
