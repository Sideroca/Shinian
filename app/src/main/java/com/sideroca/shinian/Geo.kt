package com.sideroca.shinian

import kotlin.math.cos
import kotlin.math.min

/**
 * 几何层（架构总纲 ③）
 *
 * 设计原则（总纲 四·保险②）：
 *   **不要让「平面」写死。让平面只是众多映射里的默认那一种。**
 * 于是"加圆柱"= 加一个枚举值 + 一个 `when` 分支，**不动机器里的任何其它东西**。
 *
 * 自检标准（总纲 四）：将来加圆柱时，需要改数据吗？不需要 → 上限没被锁死。
 */
object Geo {

    /** 曲面形态。加新的只改这里 + 下面的 when。 */
    enum class Surface(val label: String) {
        FLAT("平面"),
        CYLINDER("圆柱"),
        PRISM3("三棱柱"),
        SPHERE("球体")
    }

    /**
     * 一个字（或一段）经过映射后的结果。
     *
     * ⚠️ **这里故意没有 `dx`（水平位移）** —— 水平效果由渲染端「累积推进」得到
     * （屏幕上每前进一段 = 该处宽度 × k）。早先同时给了 `dx` 又累积，属于**重复计入**，
     * 相邻片段会一侧重叠、一侧露缝。**一个效果只许有一个真相来源。**
     *
     * @param dy     垂直位移
     * @param k      水平压缩：1 = 正对观察者；<1 = 转到侧面去了（笔画被压窄）
     * @param scale  整体缩放（透视：越远越小）
     * @param alpha  透明度：转到背面时应淡出
     * @param depth  0=最近 1=最远（用于排序与明暗）
     */
    data class Warp(
        val dy: Float,
        val k: Float,
        val scale: Float,
        val alpha: Float,
        val depth: Float
    )

    private val IDENTITY = Warp(0f, 1f, 1f, 1f, 0f)

    /**
     * 把一个平面点映射到曲面上。
     *
     * @param x,y    平面坐标（相对内容原点，px）
     * @param w,h    内容总宽高（px）；用来把 x 归一化
     * @param curl   曲率（0 = 完全平面；越大越弯）。半径 = w / curl
     */
    fun warp(s: Surface, x: Float, y: Float, w: Float, h: Float, curl: Float): Warp {
        if (w <= 0f || h <= 0f || curl <= 0.0001f) return IDENTITY

        // u: 沿横轴的归一化位置 0..1
        val u = (x / w).coerceIn(-0.5f, 1.5f)

        return when (s) {
            Surface.FLAT -> IDENTITY

            // ── 圆柱：把横轴卷成绕竖轴的角度（正面朝观察者）──
            Surface.CYLINDER -> {
                val theta = (u - 0.5f) * PI * curl
                val c = cos(theta)
                val depth = 1f - c                     // 0 = 最近，2 = 最远
                Warp(
                    dy = 0f,
                    k = c.coerceAtLeast(0.05f),
                    scale = persp(depth, curl),
                    alpha = smoothFade(c),
                    depth = depth * 0.5f
                )
            }

            // ── 三棱柱：横轴折成 3 个平面 ──
            Surface.PRISM3 -> {
                val seg = 3
                val t = u * seg
                val i = t.toInt().coerceIn(0, seg - 1)
                // 每个面的朝向角：-60°, 0°, +60°
                val ang = (i - (seg - 1) / 2f) * (2f * PI / seg) * curl
                val c = cos(ang)
                val depth = 1f - c
                Warp(
                    dy = 0f,
                    k = c.coerceAtLeast(0.10f),
                    scale = persp(depth, curl),
                    alpha = smoothFade(c),
                    depth = depth * 0.5f
                )
            }

            // ── 球体：y 决定纬度，x 决定经度；每行是它自己的纬线圈 ──
            Surface.SPHERE -> {
                val lat = ((y / h) - 0.5f) * PI * 0.9f * curl
                val ring = cos(lat)                    // 纬线圈半径系数（1 = 赤道）
                val theta = (u - 0.5f) * PI * curl
                val c = cos(theta) * ring
                val depth = 1f - c
                Warp(
                    dy = -(1f - ring) * h * 0.22f * curl,
                    k = c.coerceAtLeast(0.05f),
                    scale = persp(depth, curl),
                    alpha = smoothFade(c),
                    depth = depth * 0.5f
                )
            }
        }
    }

    /** 透视：离观察者越远越小。depth 0 = 最近，2 = 最远 */
    private fun persp(depth: Float, curl: Float): Float {
        val d = 2.4f - 1.4f * curl                // 曲率越大，观察距离越近 → 透视越强
        return d / (d + depth).coerceAtLeast(0.001f)
    }

    /** 转到侧面/背面时淡出 */
    private fun smoothFade(c: Float): Float = min(1f, (c - 0.02f) * 4f).coerceIn(0f, 1f)

    // ───────────────────────── 单位（总纲 四·保险①）─────────────────────────
    // 一切纵向尺寸用「行」，横向用比例。px 只在这一层出现。

    /** 行高 = 字号 × 行距倍数 */
    fun lineH(fontPx: Float, lineSpacing: Float): Float = fontPx * lineSpacing

    /** 行数 → px */
    fun lines2px(lines: Float, fontPx: Float, lineSpacing: Float): Float =
        lines * lineH(fontPx, lineSpacing)

    /** px → 行数（向上取整到整行：图高只需"收尾落在行边界上"，总纲 R4） */
    fun px2lines(px: Float, fontPx: Float, lineSpacing: Float): Float {
        val lh = lineH(fontPx, lineSpacing)
        return if (lh <= 0f) 0f else px / lh
    }

    /** 把 px 吸附到最近的整行边界 */
    fun snapToLine(px: Float, fontPx: Float, lineSpacing: Float): Float {
        val lh = lineH(fontPx, lineSpacing)
        if (lh <= 0f) return px
        return Math.round(px / lh) * lh
    }

    const val PI: Float = 3.1415927f
}
