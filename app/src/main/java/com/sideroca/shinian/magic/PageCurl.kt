package com.sideroca.shinian.magic

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * 拾念 · 魔法报纸卷页数学（纯 Kotlin，无 Android 依赖，可在 JVM 单测）。
 *
 * 坐标系（页坐标 / 视口像素）：原点左上，x 向右，y 向下，z 朝观察者（+z 贴近相机）。
 * 模型（fold-over curl，整页宽卷页）：
 *   - 折线是竖直线 x = foldX(t)，从右边界外侧向左扫到左边界外侧；
 *   - 折线左侧（d = x - foldX <= 0）：纸面平放（正面朝上）；
 *   - 折线右侧 d∈(0, πR]：纸绕半径 R 的圆筒卷起：d' = R sinθ, z = R(1-cosθ)，
 *     θ<π/2 看到正面（圆筒前段），θ>π/2 看到纸背（圆筒后段）；
 *   - d > πR：纸已翻过圆筒顶，背面朝上平铺在左侧：d' = πR - d, z = 2R（翻折背 / flap）。
 * 进度 t∈[0,1] 与 foldX 线性对应；t=1 时整张纸从左侧完全离开视口。
 *
 * 该几何是单一连续曲面：同一页上的文字/图片/视频只是"贴在这一曲面上的分层纹理"，
 * 所以静态页纹理与 live 视频/GIF 层共用同一映射（live 层按元素矩形裁剪到正面区 d<=πR）。
 */
class PageCurl(
    val width: Float,
    val height: Float,
    val radius: Float = defaultRadius(width)
) {
    companion object {
        const val REGION_FLAT_FRONT = 0
        const val REGION_ARC_FRONT = 1
        const val REGION_ARC_BACK = 2
        const val REGION_FLAP_BACK = 3

        val PI_F = PI.toFloat()
        val HALF_PI = PI_F * 0.5f

        fun defaultRadius(width: Float): Float = max(24f, width * 0.048f)
        fun margin(width: Float): Float = width * 0.02f

        /** 卷起程度包络（阴影强度用）：两端为 0，中间为 1。 */
        fun lift(progress: Float): Float {
            val t = progress.coerceIn(0f, 1f)
            return kotlin.math.sqrt(max(0f, sin(PI * t.toDouble()).toFloat()))
        }
    }

    private val margin: Float = margin(width)
    private val piR: Float = PI_F * radius

    /** 折线扫过的总距离：W + R + margin（末态圆筒最高点也在左边界之外）。 */
    val travel: Float = width + radius + margin

    fun foldX(progress: Float): Float = width - progress.coerceIn(0f, 1f) * travel
    fun progressAtFoldX(x: Float): Float = ((width - x) / travel).coerceIn(0f, 1f)

    /** 圆筒+背面在 x 方向的右端 = foldX + πR；x 超过它都是翻折的纸背（live 层要裁掉）。 */
    fun arcEndX(progress: Float): Float = foldX(progress) + piR

    /** 圆筒前/后段分界 x = foldX + πR/2（纸边侧立线）。 */
    fun seamX(progress: Float): Float = foldX(progress) + piR * 0.5f

    fun regionAt(x: Float, foldX: Float): Int {
        val d = x - foldX
        return when {
            d <= 0f -> REGION_FLAT_FRONT
            d < radius * HALF_PI -> REGION_ARC_FRONT
            d < piR -> REGION_ARC_BACK
            else -> REGION_FLAP_BACK
        }
    }

    /**
     * 页坐标点 → 卷页后 3D 位置与"朝向观察者那一面"的法线。
     * out[0..2]=位置(x,y,z) px；out[3..5]=法线（单位向量，z 分量为正表示朝观察者）。
     */
    fun map(x: Float, y: Float, foldX: Float, out: FloatArray) {
        val d = x - foldX
        var dx: Float
        var z: Float
        var nx = 0f
        var nz = 1f
        when {
            d <= 0f -> {
                dx = d
                z = 0f
            }
            d < piR -> {
                val th = d / radius
                dx = radius * sin(th)
                z = radius * (1f - cos(th))
                if (th < HALF_PI) {
                    nx = -sin(th); nz = cos(th)          // 圆筒前段：正面可见
                } else {
                    nx = sin(th); nz = -cos(th)          // 圆筒后段：纸背可见
                }
            }
            else -> {
                dx = piR - d                             // 翻折回左侧，z 抬到 2R
                z = 2f * radius
            }
        }
        out[0] = x + (dx - d)
        out[1] = y
        out[2] = z
        out[3] = nx
        out[4] = 0f
        out[5] = nz
    }

    /**
     * 跟手进度：手指按住的是圆筒最高点（x = foldX + R），反推 foldX。
     */
    fun progressAtFingerX(fingerX: Float): Float = progressAtFoldX(fingerX - radius)
}
