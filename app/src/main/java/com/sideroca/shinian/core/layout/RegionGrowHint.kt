package com.sideroca.shinian.core.layout

import kotlin.math.max
import kotlin.math.min

data class HintPoint(val x: Float, val y: Float)

data class HintRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = max(0f, right - left)
    val height: Float get() = max(0f, bottom - top)
}

/** 一条从左上角出发、按折线拐弯的提示线（只做几何，不依赖 Android）。 */
data class HintPath(val points: List<HintPoint>) {
    private val segmentLengths: List<Float> = points.zipWithNext { a, b ->
        val dx = b.x - a.x
        val dy = b.y - a.y
        kotlin.math.sqrt(dx * dx + dy * dy)
    }
    val totalLength: Float = segmentLengths.sum()

    /** progress 0..1 沿折线走的坐标；用于测试与渲染器的路径采样。 */
    fun pointAt(progress: Float): HintPoint? {
        if (points.isEmpty()) return null
        if (points.size == 1 || totalLength <= 0f) return points.first()
        var remain = progress.coerceIn(0f, 1f) * totalLength
        for (i in segmentLengths.indices) {
            val len = segmentLengths[i]
            if (remain <= len || i == segmentLengths.lastIndex) {
                val a = points[i]
                val b = points[i + 1]
                val k = if (len <= 0f) 0f else (remain / len).coerceIn(0f, 1f)
                return HintPoint(a.x + (b.x - a.x) * k, a.y + (b.y - a.y) * k)
            }
            remain -= len
        }
        return points.last()
    }
}

/**
 * 新横向文字区域诞生时的装饰性生长框参数（纯数据，存 Settings）。
 * 与文字/光标/命中完全无关，只影响绘制。
 */
data class RegionGrowStyle(
    val enabled: Boolean = true,
    /** 两条线从左上角长到右下角的总时长（毫秒），就是生长速度。 */
    val durationMs: Int = 900,
    val fadeOutMs: Int = 260,
    val lineWidthDp: Float = 1.5f,
    val cornerRadiusDp: Float = 10f,
    /** 空白区域可能无限高：框最多只画这么高（dp）。 */
    val maxHeightDp: Float = 160f,
    /** 线颜色；null=跟随当前主题 accent。 */
    val color: Int? = null,
    val alpha: Int = 255,
    /** grow=两条线生长；fade=整框淡入；growFade=生长后淡出。 */
    val mode: String = "grow",
    /** 自定义图片（作为线的笔刷纹理，不需要裁剪/取景）。 */
    val imagePath: String = "",
    val imageAlpha: Float = 1f,
    val imageScale: Float = 1f
) {
    companion object {
        val DEFAULT = RegionGrowStyle()
        val MODES = listOf("grow", "fade", "growFade")
    }
}

object RegionGrowHint {
    /** 只有铺满内容宽的横向区域才算（左右窄列、caret-only 不算）。 */
    fun isHorizontalRegion(region: TextRegion, contentWidth: Float, tolerance: Float = 0.5f): Boolean =
        !region.caretOnly && region.width > 1f &&
            region.x0 <= 0f + tolerance && region.x1 >= contentWidth - tolerance

    /** 把区域裁成可画框的矩形：贴在内容宽内，超高/无限高区域截到 maxHeightDp。 */
    fun frameRect(region: TextRegion, contentWidth: Float, density: Float, style: RegionGrowStyle): HintRect {
        val l = region.x0.coerceIn(0f, contentWidth)
        val r = region.x1.coerceIn(l, contentWidth)
        val t = region.y0.coerceAtLeast(0f)
        val maxH = (style.maxHeightDp.coerceAtLeast(16f) * density).coerceAtLeast(16f)
        val rawH = if (region.y1 > 1e7f) Float.MAX_VALUE else (region.y1 - t)
        val h = if (rawH > maxH) maxH else rawH.coerceAtLeast(1f)
        return HintRect(l, t, r, t + h)
    }

    /** 两条直角折线：A=上边→右边→右下；B=左边→下边→右下。 */
    fun paths(rect: HintRect): Pair<HintPath, HintPath> {
        val a = HintPath(listOf(
            HintPoint(rect.left, rect.top),
            HintPoint(rect.right, rect.top),
            HintPoint(rect.right, rect.bottom)
        ))
        val b = HintPath(listOf(
            HintPoint(rect.left, rect.top),
            HintPoint(rect.left, rect.bottom),
            HintPoint(rect.right, rect.bottom)
        ))
        return a to b
    }
}
