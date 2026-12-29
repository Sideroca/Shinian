package com.sideroca.shinian.core.scene3d

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 单位四元数（x, y, z, w），纯 JVM，右手系。
 *
 * 与 Transform3D 的原欧拉角约定保持一致：
 *   fromEulerDeg(xDeg, yDeg, zDeg) 的旋转矩阵 = Ry(y) * Rx(x) * Rz(z)
 *   → 与 Transform3D(rotationDeg = Vec3(x, y, z)) 的 localToWorld 旋转部分完全等价。
 *
 * 数据边界（如 infinity_slots.json 的 quat 字段）直接解析为 Quat；
 * 渲染器不要各自再转一套。
 */
data class Quat(val x: Float, val y: Float, val z: Float, val w: Float = 1f) {

    operator fun times(o: Quat): Quat = Quat(
        w * o.x + x * o.w + y * o.z - z * o.y,
        w * o.y - x * o.z + y * o.w + z * o.x,
        w * o.z + x * o.y - y * o.x + z * o.w,
        w * o.w - x * o.x - y * o.y - z * o.z
    )

    fun length(): Float = sqrt(x * x + y * y + z * z + w * w)

    fun normalized(): Quat {
        val len = length()
        return if (len > 1e-8f) Quat(x / len, y / len, z / len, w / len) else IDENTITY
    }

    fun conjugate(): Quat = Quat(-x, -y, -z, w)

    /** 单位四元数的逆 = 共轭；非单位也按 q* / |q|² 计算。 */
    fun inverse(): Quat {
        val l2 = x * x + y * y + z * z + w * w
        return if (l2 > 1e-12f) Quat(-x / l2, -y / l2, -z / l2, w / l2) else IDENTITY
    }

    fun dot(o: Quat): Float = x * o.x + y * o.y + z * o.z + w * o.w

    /** 用四元数旋转一个向量（q * v * q⁻¹）。 */
    fun rotate(v: Vec3): Vec3 {
        val qv = Quat(v.x, v.y, v.z, 0f)
        val r = this * qv * conjugate()
        return Vec3(r.x, r.y, r.z)
    }

    /** 行主序 4×4 旋转矩阵（与 Mat4 一致）。 */
    fun toMat4(): Mat4 {
        val xx = x * x; val yy = y * y; val zz = z * z
        val xy = x * y; val xz = x * z; val yz = y * z
        val wx = w * x; val wy = w * y; val wz = w * z
        return Mat4(
            floatArrayOf(
                1f - 2f * (yy + zz), 2f * (xy - wz), 2f * (xz + wy), 0f,
                2f * (xy + wz), 1f - 2f * (xx + zz), 2f * (yz - wx), 0f,
                2f * (xz - wy), 2f * (yz + wx), 1f - 2f * (xx + yy), 0f,
                0f, 0f, 0f, 1f
            )
        )
    }

    companion object {
        val IDENTITY = Quat(0f, 0f, 0f, 1f)

        fun fromAxisAngle(axis: Vec3, deg: Float): Quat {
            val n = axis.normalized()
            if (n.isZero()) return IDENTITY
            val half = Math.toRadians(deg.toDouble()) * 0.5
            val s = sin(half).toFloat()
            return Quat(n.x * s, n.y * s, n.z * s, cos(half).toFloat())
        }

        /** 欧拉角（度）→ 四元数；顺序与 Transform3D 一致：Ry(y) * Rx(x) * Rz(z)。 */
        fun fromEulerDeg(xDeg: Float, yDeg: Float, zDeg: Float): Quat =
            fromAxisAngle(Vec3.UNIT_Y, yDeg) *
                fromAxisAngle(Vec3.UNIT_X, xDeg) *
                fromAxisAngle(Vec3.UNIT_Z, zDeg)

        /** 从 3×3 旋转（取 Mat4 左上角）反推四元数；退化时返回 null。 */
        fun fromMatrix(m: Mat4): Quat? {
            val m00 = m[0, 0]; val m01 = m[0, 1]; val m02 = m[0, 2]
            val m10 = m[1, 0]; val m11 = m[1, 1]; val m12 = m[1, 2]
            val m20 = m[2, 0]; val m21 = m[2, 1]; val m22 = m[2, 2]
            val tr = m00 + m11 + m22
            val q: Quat = when {
                tr > 0f -> {
                    val s = sqrt(tr + 1f) * 2f
                    Quat((m21 - m12) / s, (m02 - m20) / s, (m10 - m01) / s, 0.25f * s)
                }
                m00 > m11 && m00 > m22 -> {
                    val s = sqrt(1f + m00 - m11 - m22) * 2f
                    Quat(0.25f * s, (m01 + m10) / s, (m02 + m20) / s, (m21 - m12) / s)
                }
                m11 > m22 -> {
                    val s = sqrt(1f + m11 - m00 - m22) * 2f
                    Quat((m01 + m10) / s, 0.25f * s, (m12 + m21) / s, (m02 - m20) / s)
                }
                else -> {
                    val s = sqrt(1f + m22 - m00 - m11) * 2f
                    Quat((m02 + m20) / s, (m12 + m21) / s, 0.25f * s, (m10 - m01) / s)
                }
            }
            if (!q.length().isFinite() || q.length() < 1e-6f) return null
            return q.normalized()
        }
    }
}
