package com.sideroca.shinian

import android.graphics.Path
import android.graphics.RectF

/** 通用形状路径（封面取景框/卡片形状共用；与 FolderShapeDrawable 的 16 形态命名一致）。 */
object ShapePaths {
    fun path(shape: String, b: RectF, radiusPx: Float = 0f): Path {
        val p = Path()
        val w = b.width()
        val h = b.height()
        val cx = b.centerX()
        val cy = b.centerY()
        val m = minOf(w, h)
        when (shape) {
            "bar", "pill" -> {
                val r = if (shape == "pill") h / 2f else m * 0.28f
                p.addRoundRect(b, r, r, Path.Direction.CW)
            }
            "circle" -> p.addOval(b, Path.Direction.CW)
            "roundrect" -> {
                val r = if (radiusPx > 0f) radiusPx.coerceAtMost(m / 2f) else m * 0.25f
                p.addRoundRect(b, r, r, Path.Direction.CW)
            }
            "cut" -> {
                val c = m * 0.154f
                p.moveTo(b.left + c, b.top); p.lineTo(b.right - c, b.top)
                p.lineTo(b.right, b.top + c); p.lineTo(b.right, b.bottom - c)
                p.lineTo(b.right - c, b.bottom); p.lineTo(b.left + c, b.bottom)
                p.lineTo(b.left, b.bottom - c); p.lineTo(b.left, b.top + c); p.close()
            }
            "triangle" -> {
                p.moveTo(cx, b.top); p.lineTo(b.right, b.top + h * 0.92f); p.lineTo(b.left, b.top + h * 0.92f); p.close()
            }
            "rect" -> p.addRect(b, Path.Direction.CW)
            "diamond" -> {
                p.moveTo(cx, b.top); p.lineTo(b.right, cy); p.lineTo(cx, b.bottom); p.lineTo(b.left, cy); p.close()
            }
            "hexagon" -> {
                p.moveTo(b.left + w * 0.24f, b.top); p.lineTo(b.left + w * 0.76f, b.top)
                p.lineTo(b.right, cy); p.lineTo(b.left + w * 0.76f, b.bottom)
                p.lineTo(b.left + w * 0.24f, b.bottom); p.lineTo(b.left, cy); p.close()
            }
            "trapezoid" -> {
                p.moveTo(b.left + w * 0.14f, b.top); p.lineTo(b.left + w * 0.86f, b.top)
                p.lineTo(b.right, b.bottom); p.lineTo(b.left, b.bottom); p.close()
            }
            "parallelogram" -> {
                p.moveTo(b.left + w * 0.16f, b.top); p.lineTo(b.right, b.top)
                p.lineTo(b.left + w * 0.84f, b.bottom); p.lineTo(b.left, b.bottom); p.close()
            }
            "arch" -> {
                val r = w / 2f
                val rb = m * 0.06f
                p.addRoundRect(b, floatArrayOf(r, r, r, r, rb, rb, rb, rb), Path.Direction.CW)
            }
            "bookmark" -> {
                p.moveTo(b.left, b.top); p.lineTo(b.right, b.top); p.lineTo(b.right, b.bottom)
                p.lineTo(cx, b.top + h * 0.80f); p.lineTo(b.left, b.bottom); p.close()
            }
            "dogear" -> {
                p.moveTo(b.left, b.top); p.lineTo(b.left + w * 0.76f, b.top)
                p.lineTo(b.right, b.top + h * 0.24f); p.lineTo(b.right, b.bottom)
                p.lineTo(b.left, b.bottom); p.close()
            }
            "bubble" -> {
                val rr = h * 0.26f
                p.addRoundRect(RectF(b.left, b.top, b.right, b.top + h * 0.86f), rr, rr, Path.Direction.CW)
                p.moveTo(b.left + w * 0.16f, b.top + h * 0.70f)
                p.lineTo(b.left + w * 0.32f, b.top + h * 0.70f)
                p.lineTo(b.left + w * 0.16f, b.bottom); p.close()
            }
            else -> {
                val r = if (radiusPx > 0f) radiusPx.coerceAtMost(m / 2f) else m * 0.25f
                p.addRoundRect(b, r, r, Path.Direction.CW)
            }
        }
        return p
    }
}
