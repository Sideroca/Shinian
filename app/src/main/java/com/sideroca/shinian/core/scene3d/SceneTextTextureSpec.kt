package com.sideroca.shinian.core.scene3d

import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private fun Float.finiteOr(fallback: Float): Float = if (isFinite()) this else fallback

enum class SceneTextAlign { START, CENTER, END }

/** 文字贴图的声明式样式（纯 JVM；Android 栅格化器负责映射 Paint/StaticLayout）。 */
data class SceneTextStyleSpec(
    val fontSizePx: Float = 16f,
    val textColor: Int = 0xFF000000.toInt(),
    val fontWeight: Int = 400,
    val italic: Boolean = false,
    val letterSpacingEm: Float = 0f,
    val lineHeightMultiplier: Float = 1.2f,
    val align: SceneTextAlign = SceneTextAlign.START,
    val fontFamily: String = "",
    val paddingPx: Int = 0,
    val maxLines: Int = 0
) {
    fun sanitized(): SceneTextStyleSpec = copy(
        fontSizePx = fontSizePx.finiteOr(16f).coerceIn(1f, 512f),
        fontWeight = fontWeight.coerceIn(100, 900),
        letterSpacingEm = letterSpacingEm.finiteOr(0f).coerceIn(-0.2f, 1f),
        lineHeightMultiplier = lineHeightMultiplier.finiteOr(1.2f).coerceIn(0.5f, 4f),
        paddingPx = paddingPx.coerceIn(0, 512),
        maxLines = maxLines.coerceAtLeast(0)
    )
}

data class SceneTextTextureSpec(
    val blockId: String,
    val text: String = "",
    val style: SceneTextStyleSpec = SceneTextStyleSpec(),
    val maxWidthPx: Int = 512,
    val maxHeightPx: Int? = null,
    /** 纹理像素缩放；夹在 MIN_SCALE..MAX_SCALE。 */
    val scale: Float = 1f,
    /** 内容修订号（不参与纹理 key，内容不变时复用缓存）。 */
    val revision: Int = 0
) {
    val effectiveScale: Float get() = scale.finiteOr(1f).coerceIn(MIN_SCALE, MAX_SCALE)
    val layoutWidthPx: Int
        get() = (maxWidthPx.coerceAtLeast(1) * effectiveScale).roundToInt().coerceAtLeast(1)
    val layoutMaxHeightPx: Int?
        get() = maxHeightPx?.takeIf { it > 0 }?.let {
            (it * effectiveScale).roundToInt().coerceAtLeast(1)
        }

    fun normalized(): SceneTextTextureSpec = copy(
        style = style.sanitized(),
        maxWidthPx = maxWidthPx.coerceAtLeast(1),
        maxHeightPx = maxHeightPx?.let { if (it > 0) it else null },
        scale = effectiveScale
    )

    /** 稳定纹理 key：blockId + 文本/样式 hash + 实际宽高上限 + 量化缩放；不含 revision。 */
    fun textureKey(): String {
        val s = normalized()
        val textHash = Integer.toHexString(s.text.hashCode())
        val styleHash = Integer.toHexString(s.style.hashCode())
        val scaleQ = (s.effectiveScale * 1000f).roundToInt()
        val maxH = s.layoutMaxHeightPx ?: 0
        return "text|${s.blockId}|$textHash|$styleHash|${s.layoutWidthPx}x$maxH@$scaleQ"
    }

    companion object {
        const val MIN_SCALE = 0.25f
        const val MAX_SCALE = 4f
    }
}

/** 通用矩形脏区（像素，右/下开区间）。 */
data class SceneDirtyRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val isEmpty: Boolean get() = right <= left || bottom <= top

    /** 与 [0,width]×[0,height] 相交；空返回 null。 */
    fun clamp(widthPx: Int, heightPx: Int): SceneDirtyRect? {
        val w = widthPx.coerceAtLeast(1)
        val h = heightPx.coerceAtLeast(1)
        val l = left.coerceIn(0, w)
        val t = top.coerceIn(0, h)
        val r = right.coerceIn(0, w)
        val b = bottom.coerceIn(0, h)
        if (r <= l || b <= t) return null
        return SceneDirtyRect(l, t, r, b)
    }

    fun union(other: SceneDirtyRect): SceneDirtyRect = SceneDirtyRect(
        minOf(left, other.left), minOf(top, other.top),
        maxOf(right, other.right), maxOf(bottom, other.bottom)
    )

    companion object {
        fun full(widthPx: Int, heightPx: Int): SceneDirtyRect =
            SceneDirtyRect(0, 0, widthPx.coerceAtLeast(0), heightPx.coerceAtLeast(0))
    }
}

/** 文字行级脏区规则：只按变化行的首尾行覆盖整行宽度，供局部重绘/局部上传。 */
object SceneTextDirtyLogic {
    fun lineHeightPx(spec: SceneTextTextureSpec): Int {
        val s = spec.normalized()
        return (s.style.fontSizePx * s.effectiveScale * s.style.lineHeightMultiplier)
            .roundToInt().coerceAtLeast(1)
    }

    fun changedLineRange(oldLines: List<String>, newLines: List<String>): IntRange? {
        val max = maxOf(oldLines.size, newLines.size)
        var first = -1
        var last = -1
        for (i in 0 until max) {
            val a = oldLines.getOrNull(i)
            val b = newLines.getOrNull(i)
            if (a != b) {
                if (first < 0) first = i
                last = i
            }
        }
        if (first < 0) return null
        return first..last
    }

    /** 从行文本比较得出脏区（整行宽 × 首末变化行）；没有变化返回 null。 */
    fun dirtyLines(
        oldLines: List<String>,
        newLines: List<String>,
        lineHeightPx: Int,
        widthPx: Int
    ): SceneDirtyRect? {
        val range = changedLineRange(oldLines, newLines) ?: return null
        val lh = lineHeightPx.coerceAtLeast(1)
        val w = widthPx.coerceAtLeast(1)
        return SceneDirtyRect(0, range.first * lh, w, (range.last + 1) * lh)
    }
}

/** 手写笔迹点（纹理局部像素坐标，pressure 0..1）。 */
data class SceneInkPoint(val x: Float, val y: Float, val pressure: Float = 1f) {
    fun sanitized(): SceneInkPoint = SceneInkPoint(
        x = if (x.isFinite()) x else 0f,
        y = if (y.isFinite()) y else 0f,
        pressure = if (pressure.isFinite()) pressure.coerceIn(0f, 1f) else 1f
    )
}

data class SceneInkStroke(
    val id: String,
    val points: List<SceneInkPoint> = emptyList(),
    val color: Int = 0xFF000000.toInt(),
    val widthPx: Float = 4f
) {
    val effectiveWidthPx: Float get() = if (widthPx.isFinite()) widthPx.coerceIn(0.5f, 256f) else 4f

    /** 笔迹包围盒（含线宽一半的膨胀）；无有效点返回 null。 */
    fun bounds(): SceneDirtyRect? {
        if (points.isEmpty()) return null
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (p in points) {
            val q = p.sanitized()
            minX = minOf(minX, q.x); maxX = maxOf(maxX, q.x)
            minY = minOf(minY, q.y); maxY = maxOf(maxY, q.y)
        }
        val pad = effectiveWidthPx * 0.5f
        return SceneDirtyRect(
            (minX - pad).toInt(), (minY - pad).toInt(),
            kotlin.math.ceil((maxX + pad).toDouble()).toInt(),
            kotlin.math.ceil((maxY + pad).toDouble()).toInt()
        )
    }
}

data class SceneInkOverlaySpec(
    val blockId: String,
    val strokes: List<SceneInkStroke> = emptyList(),
    val revision: Int = 0
) {
    fun bounds(): SceneDirtyRect? {
        var out: SceneDirtyRect? = null
        for (s in strokes) {
            val b = s.bounds() ?: continue
            out = out?.union(b) ?: b
        }
        return out
    }
}

/**
 * 纹理变换草稿（归一化 UV，0..1，中心 0.5,0.5；flip → scale → rotate → offset）。
 * 纯 JVM，Android 侧可用 Matrix 复用同一参数；不直接修改任何页面。
 */
data class SceneTextureTransformSpec(
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val rotationDeg: Float = 0f,
    val flipX: Boolean = false,
    val flipY: Boolean = false
) {
    fun sanitized(): SceneTextureTransformSpec = copy(
        scaleX = scaleX.finiteOr(1f).coerceIn(0.01f, 100f),
        scaleY = scaleY.finiteOr(1f).coerceIn(0.01f, 100f),
        offsetX = offsetX.finiteOr(0f).coerceIn(-10f, 10f),
        offsetY = offsetY.finiteOr(0f).coerceIn(-10f, 10f),
        rotationDeg = rotationDeg.finiteOr(0f)
    )

    fun mapNormalized(u: Float, v: Float): Pair<Float, Float> {
        val s = sanitized()
        var dx = (u - 0.5f) * s.scaleX
        var dy = (v - 0.5f) * s.scaleY
        if (s.flipX) dx = -dx
        if (s.flipY) dy = -dy
        val rad = Math.toRadians(s.rotationDeg.toDouble())
        val c = cos(rad).toFloat()
        val sn = sin(rad).toFloat()
        val rx = dx * c - dy * sn
        val ry = dx * sn + dy * c
        return (0.5f + rx + s.offsetX) to (0.5f + ry + s.offsetY)
    }
}
