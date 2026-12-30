package com.sideroca.shinian.core.paper

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * 下采样后的壁纸/背景亮度图（纯 JVM；调用方在壁纸变化时从 Bitmap/Drawable/动态图首帧采样一次并缓存）。
 * 坐标归一化 0..1，行优先；值 = WCAG 2.x 相对亮度（0=黑，1=白）。
 */
data class PaperLumaImage(
    val width: Int,
    val height: Int,
    val luma: FloatArray
) {
    init {
        require(width > 0 && height > 0) { "luma image size must be positive" }
        require(luma.size == width * height) { "luma pixel count mismatch" }
    }

    fun sampleAt(u: Float, v: Float): Float {
        val x = (u.coerceIn(0f, 1f) * (width - 1)).toInt().coerceIn(0, width - 1)
        val y = (v.coerceIn(0f, 1f) * (height - 1)).toInt().coerceIn(0, height - 1)
        return luma[y * width + x]
    }
}

/**
 * 自动可读性纸底的全局配置（由壁纸亮度/对比度 + 主题纸色/自定义纸底色 + 用户开关/强度算出，壁纸或主题变化才重算）。
 * - color：主题纸色/自定义纸底色的可读性校正结果（绝不写死黄色）；
 * - heightPct：纸底高度百分比（复用 paperVeilHeight 设置）；
 * - enabled：开关打开、强度>0 且壁纸确实有对比度不足区域时才为 true。
 */
data class PaperAutoProfile(
    val enabled: Boolean,
    val color: Int,
    val heightPct: Int,
    val strength: Float,
    val threshold: Float,
    val averageLuminance: Float,
    val worstContrast: Float,
    val needsBackdrop: Boolean
)

/** 单段（自然段）局部纸底决定：alpha 0 表示不需要画。 */
data class PaperAutoDecision(
    val effect: Float,
    val alpha: Int,
    val color: Int,
    val heightPct: Int
)

/** 编辑器缓存下来的自动纸底上下文（luma + profile 只在壁纸/主题/设置变化时更新）。 */
data class PaperAutoContext(
    val luma: PaperLumaImage,
    val profile: PaperAutoProfile,
    val scrimPct: Int,
    val scrimColor: Int
)

/** 每次绘制附带的视口映射（不重新采样图片；只帮助把页内坐标映射到壁纸归一化坐标）。 */
data class PaperAutoRenderSpec(
    val luma: PaperLumaImage,
    val profile: PaperAutoProfile,
    val scrimPct: Int,
    val scrimColor: Int,
    val rootWidth: Float,
    val rootHeight: Float,
    val editorLeftInRoot: Float,
    val editorTopInRoot: Float,
    val paddingLeft: Float,
    val paddingTop: Float
)

/**
 * 自动可读性纸底纯 JVM 算法（复用 PaperBackdropPainter.drawAuto / ReadabilityLab 的 WCAG 采样思路）：
 * 1) 壁纸/背景图亮度图 → analyze() 决定是否启用、纸底色（主题色/自定义色/对比度校正）、高度百分比、强度；
 * 2) 每段文字按页内矩形映射到壁纸归一化区域 → sampleNormalizedRect + decideRegion 算该段是否需要纸底与透明度；
 * 3) 所有颜色/阈值都从输入来；没有写死黄色；深色主题/浅色主题都通过对比度校正兼容。
 */
object PaperReadability {
    const val DEFAULT_THRESHOLD = 4.5f

    fun relativeLuminance(argb: Int): Float {
        val r = ((argb shr 16) and 0xFF) / 255f
        val g = ((argb shr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        fun lin(x: Float): Float =
            if (x <= 0.04045f) x / 12.92f
            else ((x + 0.055f) / 1.055f).toDouble().pow(2.4).toFloat()
        return 0.2126f * lin(r) + 0.7152f * lin(g) + 0.0722f * lin(b)
    }

    fun contrastRatio(l1: Float, l2: Float): Float {
        // 非有限亮度不制造虚假高对比度；非法输入按无对比度优势处理。
        if (!l1.isFinite() || !l2.isFinite()) return 1f
        val a = l1.coerceIn(0f, 1f)
        val b = l2.coerceIn(0f, 1f)
        val hi = max(a, b)
        val lo = min(a, b)
        return (hi + 0.05f) / (lo + 0.05f)
    }

    private fun safeThreshold(threshold: Float): Float =
        if (!threshold.isFinite()) DEFAULT_THRESHOLD else threshold.coerceIn(1f, 21f)

    private fun safeStrength(strength: Float): Float =
        if (strength.isNaN()) 0f else strength.coerceIn(0f, 1f)

    private fun sanitizeLuma(v: Float): Float? =
        if (v.isFinite()) v.coerceIn(0f, 1f) else null

    fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

    fun lumaImageFromPixels(width: Int, height: Int, argbPixels: IntArray): PaperLumaImage {
        require(width > 0 && height > 0) { "image size must be positive" }
        require(argbPixels.size >= width * height) { "pixel buffer too small" }
        val luma = FloatArray(width * height) { relativeLuminance(argbPixels[it]) }
        return PaperLumaImage(width, height, luma)
    }

    /**
     * 从整张壁纸亮度图 + 主题/用户设置决定自动纸底全局配置。
     * [scrimPct]/[scrimColor] 与笔记壁纸遮罩一致：实际看到的是壁纸与遮罩色的混合。
     */
    fun analyze(
        wallpaper: PaperLumaImage?,
        basePaperColor: Int,
        textColor: Int,
        customVeilColor: Int = 0,
        veilHeightPct: Int = 35,
        strengthPct: Int = 70,
        threshold: Float = DEFAULT_THRESHOLD,
        scrimPct: Int = 0,
        scrimColor: Int = basePaperColor,
        userEnabled: Boolean = true
    ): PaperAutoProfile {
        val safeThreshold = safeThreshold(threshold)
        val color = ensurePaperColorContrast(
            if (customVeilColor != 0) customVeilColor else basePaperColor,
            textColor,
            safeThreshold
        )
        val height = if (veilHeightPct <= 0) 0 else veilHeightPct.coerceAtMost(100)
        val strength = safeStrength(strengthPct / 100f)
        if (!userEnabled || wallpaper == null || wallpaper.luma.isEmpty()) {
            return PaperAutoProfile(
                enabled = false, color = color, heightPct = height, strength = strength,
                threshold = safeThreshold, averageLuminance = 0f,
                worstContrast = Float.POSITIVE_INFINITY, needsBackdrop = false
            )
        }
        val textLum = relativeLuminance(textColor)
        val scrimA = if (scrimPct <= 0) 0f else scrimPct.coerceAtMost(100) / 100f
        val scrimLum = relativeLuminance(scrimColor)
        // 过滤 NaN/Inf 并夹到 0..1；全非法时按无壁纸处理，避免 NaN 让 enabled 误判。
        val blendedList = ArrayList<Float>(wallpaper.luma.size)
        for (raw in wallpaper.luma) {
            val v = sanitizeLuma(raw) ?: continue
            blendedList.add(v * (1f - scrimA) + scrimLum * scrimA)
        }
        if (blendedList.isEmpty()) {
            return PaperAutoProfile(
                enabled = false, color = color, heightPct = height, strength = strength,
                threshold = safeThreshold, averageLuminance = 0f,
                worstContrast = Float.POSITIVE_INFINITY, needsBackdrop = false
            )
        }
        val blended = blendedList.toFloatArray()
        var sum = 0f
        for (v in blended) sum += v
        val avg = sum / blended.size
        val sorted = blended.sortedArray()
        // 全局判断用最暗/最亮（存在任意明显对比不足区域就认为自动模式有工作可做）；
        // 逐段实际透明度由 decideRegion 用 15%/85% 分位决定，避免孤立噪点过度触发。
        val worstBg = if (textLum <= avg) sorted.first() else sorted.last()
        val worstContrast = contrastRatio(textLum, worstBg)
        val needs = worstContrast < safeThreshold
        return PaperAutoProfile(
            enabled = needs && strength > 0f,
            color = color,
            heightPct = height,
            strength = strength,
            threshold = safeThreshold,
            averageLuminance = avg,
            worstContrast = worstContrast,
            needsBackdrop = needs
        )
    }

    /**
     * 把纸底色校正到与正文至少达到 [threshold] 对比度（保留原色相/主题色，只往白或黑方向混合）。
     * 深色主题纸底 + 浅字会留在暗色，浅色主题纸底 + 深字会留在亮色；如果主题纸色本身对比度足够则原样返回。
     */
    fun ensurePaperColorContrast(color: Int, textColor: Int, threshold: Float): Int {
        val alpha = (color ushr 24) and 0xFF
        val base = if (alpha == 0) (color or 0xFF000000.toInt()) else color
        val textLum = relativeLuminance(textColor)
        val targetThreshold = safeThreshold(threshold)
        if (contrastRatio(relativeLuminance(base), textLum) >= targetThreshold) return base
        val target = if (textLum < 0.5f) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
        var lo = 0f
        var hi = 1f
        var best = target
        repeat(18) {
            val mid = (lo + hi) / 2f
            val c = mixArgb(base, target, mid)
            if (contrastRatio(relativeLuminance(c), textLum) >= targetThreshold) {
                best = c
                hi = mid
            } else {
                lo = mid
            }
        }
        return best
    }

    private fun mixArgb(a: Int, b: Int, t: Float): Int {
        val tt = t.coerceIn(0f, 1f)
        fun ch(shift: Int): Int {
            val ca = (a shr shift) and 0xFF
            val cb = (b shr shift) and 0xFF
            return (ca + (cb - ca) * tt).toInt().coerceIn(0, 255)
        }
        val alpha = ((a ushr 24) and 0xFF).let { if (it == 0) 255 else it }
        return (alpha shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** 在归一化矩形 [u0,v0,u1,v1] 内按 5×3（可调）网格采样壁纸亮度。 */
    fun sampleNormalizedRect(
        luma: PaperLumaImage,
        u0: Float,
        v0: Float,
        u1: Float,
        v1: Float,
        gridX: Int = 5,
        gridY: Int = 3
    ): FloatArray {
        val gxN = gridX.coerceAtLeast(1)
        val gyN = gridY.coerceAtLeast(1)
        val left = min(u0, u1)
        val right = max(u0, u1)
        val top = min(v0, v1)
        val bottom = max(v0, v1)
        val out = FloatArray(gxN * gyN)
        var idx = 0
        for (gy in 0 until gyN) {
            for (gx in 0 until gxN) {
                val u = left + (gx + 0.5f) / gxN * (right - left)
                val v = top + (gy + 0.5f) / gyN * (bottom - top)
                out[idx++] = luma.sampleAt(u, v)
            }
        }
        return out
    }

    /**
     * 页内坐标 → 壁纸归一化坐标（壁纸按 root 视口 centerCrop 铺满，和旧 PaperBackdropPainter.drawAuto 同一映射）。
     * 返回 [u0,v0,u1,v1]；视口/图片/坐标非法（0/负/NaN/Inf）返回 null。
     * 注意：动态/图片壁纸的 focus/zoom 取景未带入本映射，按 centerCrop 近似（见 docs/00-当前事实.md）。
     */
    fun viewportRectToNormalized(
        spec: PaperAutoRenderSpec,
        pageLeft: Float,
        pageTop: Float,
        pageRight: Float,
        pageBottom: Float
    ): FloatArray? {
        val img = spec.luma
        if (!spec.rootWidth.isFinite() || !spec.rootHeight.isFinite() ||
            !spec.editorLeftInRoot.isFinite() || !spec.editorTopInRoot.isFinite() ||
            !spec.paddingLeft.isFinite() || !spec.paddingTop.isFinite()) return null
        if (spec.rootWidth <= 0f || spec.rootHeight <= 0f) return null
        if (!pageLeft.isFinite() || !pageTop.isFinite() || !pageRight.isFinite() || !pageBottom.isFinite()) return null
        val iw = img.width.toFloat()
        val ih = img.height.toFloat()
        if (iw <= 0f || ih <= 0f) return null
        val scale = max(spec.rootWidth / iw, spec.rootHeight / ih)
        val offX = (spec.rootWidth - iw * scale) / 2f
        val offY = (spec.rootHeight - ih * scale) / 2f
        val left = spec.editorLeftInRoot + spec.paddingLeft + pageLeft
        val top = spec.editorTopInRoot + spec.paddingTop + pageTop
        val right = spec.editorLeftInRoot + spec.paddingLeft + pageRight
        val bottom = spec.editorTopInRoot + spec.paddingTop + pageBottom
        fun u(x: Float): Float = ((x - offX) / scale) / iw
        fun v(y: Float): Float = ((y - offY) / scale) / ih
        return floatArrayOf(u(left), v(top), u(right), v(bottom))
    }

    /**
     * 单段纸底透明度决定：与 PaperBackdropPainter.drawAuto 同一套 WCAG 对比度公式。
     * 手动纸底/排除由 renderer 在该段跳过（手动优先），不在本函数里处理。
     * 非有限样本被忽略；strength/threshold 非法时按安全默认（0 / 4.5）处理。
     */
    fun decideRegion(
        samples: FloatArray,
        textColors: IntArray,
        scrimPct: Int,
        scrimColor: Int,
        threshold: Float,
        strength: Float,
        color: Int,
        heightPct: Int
    ): PaperAutoDecision {
        val safeStrength = safeStrength(strength)
        val safeHeight = if (heightPct <= 0) 0 else heightPct.coerceAtMost(100)
        if (samples.isEmpty() || textColors.isEmpty() || safeStrength <= 0f) {
            return PaperAutoDecision(0f, 0, color, safeHeight)
        }
        val scrimA = if (scrimPct <= 0) 0f else scrimPct.coerceAtMost(100) / 100f
        val scrimLum = relativeLuminance(scrimColor)
        val lumsList = ArrayList<Float>(samples.size)
        for (raw in samples) {
            val v = sanitizeLuma(raw) ?: continue
            lumsList.add(v * (1f - scrimA) + scrimLum * scrimA)
        }
        if (lumsList.isEmpty()) return PaperAutoDecision(0f, 0, color, safeHeight)
        val lums = lumsList.toFloatArray()
        var sum = 0f
        for (v in lums) sum += v
        val avg = sum / lums.size
        val sorted = lums.sortedArray()
        val lo = sorted[(sorted.size * 0.15f).toInt().coerceIn(0, sorted.size - 1)]
        val hi = sorted[(sorted.size * 0.85f).toInt().coerceIn(0, sorted.size - 1)]
        val safeThreshold = safeThreshold(threshold)
        var maxEffect = 0f
        for (tc in textColors) {
            val textLum = relativeLuminance(tc)
            val worst = if (textLum <= avg) lo else hi
            val cont = contrastRatio(textLum, worst)
            val need = if (cont < safeThreshold) ((safeThreshold - cont) / safeThreshold).coerceIn(0f, 1f) else 0f
            val effect = (need * safeStrength).coerceIn(0f, 1f)
            if (effect > maxEffect) maxEffect = effect
        }
        val alpha = (255f * maxEffect * 0.8f).toInt().coerceIn(0, 255)
        return PaperAutoDecision(maxEffect, alpha, color, safeHeight)
    }
}
