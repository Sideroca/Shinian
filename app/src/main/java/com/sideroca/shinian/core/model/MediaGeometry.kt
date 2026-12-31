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
 * - 显示框：按 width/height 与 shapeAspectRatio 在占位框中心居中（旧数据无覆盖时两者完全相等）；
 * - 旋转：绕占位框中心；旋转后的外接矩形只用于排版/避让。
 */
object MediaGeometry {

    /**
     * 第三档统一面积：把旧数据里“显示框/占位框”两套尺寸合并成一份。
     * 以排版一直在用的占位框尺寸为准（文字避让/命中/面积滑条用的就是它），
     * 清掉 placeholder* 覆盖；形状参数/旋转/位置保留。旧笔记加载时调用，
     * 之后绘制/覆盖层/命中/拖动都看到同一矩形，不再出现“文字躲小框、视频画大框”重叠。
     */
    fun unifiedArea(pl: MediaPlacement): MediaPlacement {
        val w = pl.occupancyWidth.takeIf { it.isFinite() && it > 0.01f } ?: pl.width
        val h = pl.occupancyHeight.takeIf { it.isFinite() && it > 0.01f } ?: pl.height
        if (!pl.hasPlaceholderOverride && pl.width == w && pl.height == h) return pl
        return pl.copy(
            width = w,
            height = h,
            placeholderWidth = null,
            placeholderHeight = null,
            placeholderScale = 1f,
            placeholderFixed = false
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

    /** 旋转后占位框的轴对齐外接矩形（排版切区域用）。 */
    fun rotatedOccupancyBounds(pl: MediaPlacement): MediaBox {
        val occ = occupancyBox(pl)
        if (pl.rotationDeg == 0f) return occ
        val rad = Math.toRadians(pl.rotationDeg.toDouble())
        val c = kotlin.math.abs(kotlin.math.cos(rad)).toFloat()
        val s = kotlin.math.abs(kotlin.math.sin(rad)).toFloat()
        val halfW = (c * occ.width + s * occ.height) / 2f
        val halfH = (s * occ.width + c * occ.height) / 2f
        return MediaBox(occ.centerX - halfW, occ.centerY - halfH, occ.centerX + halfW, occ.centerY + halfH)
    }

    /** 点是否落在（可旋转的）占位框内；命中不按显示形状裁切。 */
    fun occupancyContains(pl: MediaPlacement, x: Float, y: Float, eps: Float = 0.01f): Boolean {
        val occ = occupancyBox(pl)
        if (occ.width <= 0f || occ.height <= 0f) return false
        if (pl.rotationDeg == 0f) return occ.contains(x, y, eps)
        val rad = Math.toRadians(-pl.rotationDeg.toDouble())
        val c = kotlin.math.cos(rad).toFloat()
        val s = kotlin.math.sin(rad).toFloat()
        val dx = x - occ.centerX
        val dy = y - occ.centerY
        val lx = dx * c - dy * s
        val ly = dx * s + dy * c
        return kotlin.math.abs(lx) <= occ.width / 2f + eps && kotlin.math.abs(ly) <= occ.height / 2f + eps
    }

    /** 实际生效圆角（按显示框短边一半封顶；CAPSULE 固定半高/半宽）。 */
    fun effectiveCornerRadius(pl: MediaPlacement, box: MediaBox = displayBox(pl)): Float {
        val maxR = minOf(box.width, box.height).coerceAtLeast(0f) / 2f
        return if (pl.shape == MediaShape.CAPSULE) maxR
        else pl.cornerRadius.coerceAtLeast(0f).coerceAtMost(maxR)
    }
}
