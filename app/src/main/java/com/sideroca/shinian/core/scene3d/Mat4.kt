package com.sideroca.shinian.core.scene3d

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * 4×4 行主序矩阵（纯 JVM，不依赖 Android）。
 * 约定：A * B 表示先应用 B，再应用 A；mapPoint 默认做齐次除法（w != 0）。
 */
class Mat4(private val m: FloatArray) {
    init {
        require(m.size == 16) { "Mat4 needs 16 floats" }
    }

    operator fun get(row: Int, col: Int): Float = m[row * 4 + col]

    fun toFloatArray(): FloatArray = m.copyOf()

    operator fun times(o: Mat4): Mat4 {
        val r = FloatArray(16)
        for (row in 0 until 4) {
            for (col in 0 until 4) {
                var sum = 0f
                for (k in 0 until 4) sum += this[row, k] * o[k, col]
                r[row * 4 + col] = sum
            }
        }
        return Mat4(r)
    }

    fun transform(v: Vec4): Vec4 = Vec4(
        m[0] * v.x + m[1] * v.y + m[2] * v.z + m[3] * v.w,
        m[4] * v.x + m[5] * v.y + m[6] * v.z + m[7] * v.w,
        m[8] * v.x + m[9] * v.y + m[10] * v.z + m[11] * v.w,
        m[12] * v.x + m[13] * v.y + m[14] * v.z + m[15] * v.w
    )

    /** 变换点并做透视除法；w 接近 0 时返回未除法结果（调用方应检查 project 返回值）。 */
    fun mapPoint(p: Vec3): Vec3 {
        val v = transform(Vec4(p.x, p.y, p.z, 1f))
        return if (abs(v.w) > 1e-8f) Vec3(v.x / v.w, v.y / v.w, v.z / v.w)
        else Vec3(v.x, v.y, v.z)
    }

    /** 变换方向（w=0，不受平移影响）。 */
    fun mapDirection(d: Vec3): Vec3 {
        val v = transform(Vec4(d.x, d.y, d.z, 0f))
        return Vec3(v.x, v.y, v.z)
    }

    /** 通用 4×4 逆矩阵（Gauss-Jordan）；奇异矩阵返回 null。 */
    fun inverse(): Mat4? {
        val a = Array(4) { FloatArray(8) }
        for (r in 0 until 4) {
            for (c in 0 until 4) a[r][c] = m[r * 4 + c]
            a[r][4 + r] = 1f
        }
        for (col in 0 until 4) {
            var pivot = col
            var best = abs(a[col][col])
            for (r in col + 1 until 4) {
                val v = abs(a[r][col])
                if (v > best) { best = v; pivot = r }
            }
            if (best < 1e-8f) return null
            if (pivot != col) {
                val tmp = a[col]; a[col] = a[pivot]; a[pivot] = tmp
            }
            val div = a[col][col]
            for (c in 0 until 8) a[col][c] /= div
            for (r in 0 until 4) {
                if (r == col) continue
                val factor = a[r][col]
                if (abs(factor) > 1e-12f) {
                    for (c in 0 until 8) a[r][c] -= factor * a[col][c]
                }
            }
        }
        val out = FloatArray(16)
        for (r in 0 until 4) for (c in 0 until 4) out[r * 4 + c] = a[r][4 + c]
        return Mat4(out)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Mat4) return false
        for (i in 0 until 16) if (abs(m[i] - other.m[i]) > 1e-6f) return false
        return true
    }

    override fun hashCode(): Int {
        var h = 1
        for (i in 0 until 16) h = 31 * h + m[i].toBits()
        return h
    }

    override fun toString(): String =
        "Mat4([" + m.joinToString(", ") { String.format("%.4f", it) } + "])"

    companion object {
        fun identity(): Mat4 = Mat4(floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f
        ))

        fun translation(x: Float, y: Float, z: Float): Mat4 = Mat4(floatArrayOf(
            1f, 0f, 0f, x,
            0f, 1f, 0f, y,
            0f, 0f, 1f, z,
            0f, 0f, 0f, 1f
        ))

        fun translation(v: Vec3): Mat4 = translation(v.x, v.y, v.z)

        fun scale(sx: Float, sy: Float, sz: Float): Mat4 = Mat4(floatArrayOf(
            sx, 0f, 0f, 0f,
            0f, sy, 0f, 0f,
            0f, 0f, sz, 0f,
            0f, 0f, 0f, 1f
        ))

        fun scale(v: Vec3): Mat4 = scale(v.x, v.y, v.z)

        fun rotationX(deg: Float): Mat4 {
            val r = Math.toRadians(deg.toDouble())
            val c = cos(r).toFloat()
            val s = sin(r).toFloat()
            return Mat4(floatArrayOf(
                1f, 0f, 0f, 0f,
                0f, c, -s, 0f,
                0f, s, c, 0f,
                0f, 0f, 0f, 1f
            ))
        }

        fun rotationY(deg: Float): Mat4 {
            val r = Math.toRadians(deg.toDouble())
            val c = cos(r).toFloat()
            val s = sin(r).toFloat()
            return Mat4(floatArrayOf(
                c, 0f, s, 0f,
                0f, 1f, 0f, 0f,
                -s, 0f, c, 0f,
                0f, 0f, 0f, 1f
            ))
        }

        fun rotationZ(deg: Float): Mat4 {
            val r = Math.toRadians(deg.toDouble())
            val c = cos(r).toFloat()
            val s = sin(r).toFloat()
            return Mat4(floatArrayOf(
                c, -s, 0f, 0f,
                s, c, 0f, 0f,
                0f, 0f, 1f, 0f,
                0f, 0f, 0f, 1f
            ))
        }
    }
}
