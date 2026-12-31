package com.sideroca.shinian.core.model

/** 页内本地坐标的轴对齐矩形（left/top/right/bottom）。 */
data class MediaBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    fun contains(x: Float, y: Float, eps: Float = 0.01f): Boolean =
        x >= left - eps && x <= right + eps && y >= top - eps && y <= bottom + eps
}

/**
 * 媒体占位框/显示框的唯一纯 JVM 几何规则：
 * - 占位框：排版/命中/选择/插入避让/面积滑条；x/y 是占位框左上角；
 * - 显示框：与占位框同一矩形（形状只负责裁切）；旧数据未 unified 时保留兼容分支；
 * - 旋转：只作用于视觉，在固定占位矩形内缩放/裁切，不再用旋转 AABB 反向撑大占位框。
 */
object MediaGeometry {

    /**
     * 统一面积：把旧数据里“显示框/占位框”两套尺寸合并成一份，保持原比例。
     * - 只给单边 placeholder 覆盖时，用原显示宽高比补全另一边，避免比例失真；
     * - 清掉 placeholder* 覆盖/placeholderFixed/shapeAspectRatio（形状只裁切，不再缩显示框）；
     * - 形状参数/旋转/位置保留。旧笔记加载时调用，之后绘制/排版/命中/拖动同源。
     */
    fun unifiedArea(pl: MediaPlacement): MediaPlacement {
        val displayW = pl.width.takeIf { it.isFinite() && it > 0.01f } ?: 1f
        val displayH = pl.height.takeIf { it.isFinite() && it > 0.01f } ?: 1f
        val ratio = displayW / displayH
        val pw = pl.placeholderWidth?.takeIf { it.isFinite() && it > 0.01f }
        val ph = pl.placeholderHeight?.takeIf { it.isFinite() && it > 0.01f }
        val scale = pl.placeholderScale.takeIf { it.isFinite() && it > 0.01f } ?: 1f
        val w: Float
        val h: Float
        when {
            pw != null && ph != null -> {
                w = pw
                h = ph
            }
            pw != null -> {
                w = pw
                h = (pw / ratio).takeIf { it.isFinite() && it > 0.01f } ?: displayH
            }
            ph != null -> {
                h = ph
                w = (ph * ratio).takeIf { it.isFinite() && it > 0.01f } ?: displayW
            }
            else -> {
                w = (displayW * scale).takeIf { it.isFinite() && it > 0.01f } ?: displayW
                h = (displayH * scale).takeIf { it.isFinite() && it > 0.01f } ?: displayH
            }
        }
        if (!pl.hasPlaceholderOverride && !pl.placeholderFixed && pl.shapeAspectRatio <= 0f &&
            pl.width == w && pl.height == h
        ) return pl
        return pl.copy(
            width = w,
            height = h,
            placeholderWidth = null,
            placeholderHeight = null,
            placeholderScale = 1f,
            placeholderFixed = false,
            shapeAspectRatio = 0f
        )
    }

    fun occupancyBox(pl: MediaPlacement): MediaBox =
        MediaBox(pl.x, pl.y, pl.x + pl.occupancyWidth, pl.y + pl.occupancyHeight)

    /** 显示框：无占位覆盖/宽高比时与旧 placement 矩形逐值相等，保证旧笔记默认行为零变化。 */
    fun displayBox(pl: MediaPlacement): MediaBox {
        if (!pl.hasPlaceholderOverride && pl.shapeAspectRatio <= 0f) {
            return MediaBox(pl.x, pl.y, pl.x + pl.width, pl.y + pl.height)
        }
        val occ = occupancyBox(pl)
        var w = pl.width.coerceAtLeast(0f)
        var h = pl.height.coerceAtLeast(0f)
        val ratio = pl.shapeAspectRatio
        if (ratio > 0f && w > 0f && h > 0f) {
            val cur = w / h
            if (cur > ratio) w = h * ratio else h = w / ratio
        }
        return MediaBox(
            occ.centerX - w / 2f,
            occ.centerY - h / 2f,
            occ.centerX + w / 2f,
            occ.centerY + h / 2f
        )
    }

    /** 布局/避让用占位框：旋转只作用于视觉，不再用旋转 AABB 向上扩行高。 */
    fun rotatedOccupancyBounds(pl: MediaPlacement): MediaBox = occupancyBox(pl)

    /** 旋转后视觉矩形在原占位框内的等比缩放系数（<=1）；旋转不会撑大行高/占位框。 */
    fun visualRotationScale(pl: MediaPlacement): Float {
        val occ = occupancyBox(pl)
        if (occ.width <= 0.01f || occ.height <= 0.01f) return 1f
        val deg = ((pl.rotationDeg % 360f) + 360f) % 360f
        if (deg < 0.01f || kotlin.math.abs(deg - 360f) < 0.01f) return 1f
        val disp = displayBox(pl)
        val w = disp.width.coerceAtLeast(0.01f)
        val h = disp.height.coerceAtLeast(0.01f)
        val rad = Math.toRadians(deg.toDouble())
        val c = kotlin.math.abs(kotlin.math.cos(rad)).toFloat()
        val s = kotlin.math.abs(kotlin.math.sin(rad)).toFloat()
        val bw = c * w + s * h
        val bh = s * w + c * h
        if (bw <= 0.01f || bh <= 0.01f) return 1f
        return minOf(1f, occ.width / bw, occ.height / bh).coerceAtLeast(0.01f)
    }

    /** 点是否落在占位框内；命中按统一占位矩形，不按旋转 AABB/显示形状裁切。 */
    fun occupancyContains(pl: MediaPlacement, x: Float, y: Float, eps: Float = 0.01f): Boolean {
        val occ = occupancyBox(pl)
        if (occ.width <= 0f || occ.height <= 0f) return false
        return occ.contains(x, y, eps)
    }

    /** 实际生效圆角（按显示框短边一半封顶；CAPSULE 固定半高/半宽）。 */
    fun effectiveCornerRadius(pl: MediaPlacement, box: MediaBox = displayBox(pl)): Float {
        val maxR = minOf(box.width, box.height).coerceAtLeast(0f) / 2f
        return if (pl.shape == MediaShape.CAPSULE) maxR
        else pl.cornerRadius.coerceAtLeast(0f).coerceAtMost(maxR)
    }
}
