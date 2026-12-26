package com.sideroca.shinian

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

/**
 * 文件夹按钮 · 形状底（16 种形状）。
 * 几何规格：参考闪译悬浮球（圆 / 圆角方形 / 切角八边形 / 三角形 / 竖长方形）+ 扩展形状
 * （胶囊 / 菱形 / 六边形 / 梯形 / 平行四边形 / 拱形 / 书签 / 折角 / 气泡 / 双卡叠 / 邮票）。
 * fillColor == 0 表示「素笺」：纸白底 + 细描边。
 */
class FolderShapeDrawable(
    private val shape: String,
    private val fillColor: Int,
    private val strokePx: Float
) : Drawable() {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFFE6DDC6.toInt()
        strokeWidth = if (strokePx > 0f) strokePx else 1f
    }
    private var alphaMul = 255

    override fun draw(canvas: Canvas) {
        val b = RectF(bounds)
        if (b.isEmpty) return
        val paper = fillColor == 0
        if (shape == "stack") {
            val r = b.width() * 0.20f
            val back = Path().apply {
                addRoundRect(
                    RectF(b.left + b.width() * 0.14f, b.top, b.right, b.top + b.height() * 0.86f),
                    r, r, Path.Direction.CW
                )
            }
            val front = Path().apply {
                addRoundRect(
                    RectF(b.left, b.top + b.height() * 0.14f, b.left + b.width() * 0.86f, b.bottom),
                    r, r, Path.Direction.CW
                )
            }
            val c = if (paper) 0xFFFFFDF7.toInt() else fillColor
            fill.color = c
            fill.alpha = (alphaMul * 0.40f).toInt()
            canvas.drawPath(back, fill)
            fill.alpha = alphaMul
            canvas.drawPath(front, fill)
            if (paper) {
                stroke.alpha = alphaMul
                canvas.drawPath(back, stroke)
                canvas.drawPath(front, stroke)
            }
            return
        }
        // 素笺模式：路径内缩半个描边宽，避免描边被裁掉
        val inset = if (paper) stroke.strokeWidth / 2f else 0f
        val pb = RectF(b.left + inset, b.top + inset, b.right - inset, b.bottom - inset)
        val p = pathFor(pb)
        fill.color = if (paper) 0xFFFFFDF7.toInt() else fillColor
        fill.alpha = alphaMul
        canvas.drawPath(p, fill)
        if (paper) {
            stroke.alpha = alphaMul
            canvas.drawPath(p, stroke)
        }
    }

    private fun pathFor(b: RectF): Path {
        val p = Path()
        val w = b.width()
        val h = b.height()
        val cx = b.centerX()
        val cy = b.centerY()
        val m = minOf(w, h)
        when (shape) {
            "bar" -> {
                val r = m * 0.28f
                p.addRoundRect(b, r, r, Path.Direction.CW)
            }
            "circle" -> p.addOval(b, Path.Direction.CW)
            "roundrect" -> {
                val r = m * 0.25f
                p.addRoundRect(b, r, r, Path.Direction.CW)
            }
            "cut" -> {
                val c = m * 0.154f
                p.moveTo(b.left + c, b.top)
                p.lineTo(b.right - c, b.top)
                p.lineTo(b.right, b.top + c)
                p.lineTo(b.right, b.bottom - c)
                p.lineTo(b.right - c, b.bottom)
                p.lineTo(b.left + c, b.bottom)
                p.lineTo(b.left, b.bottom - c)
                p.lineTo(b.left, b.top + c)
                p.close()
            }
            "triangle" -> {
                p.moveTo(cx, b.top)
                p.lineTo(b.right, b.top + h * 0.92f)
                p.lineTo(b.left, b.top + h * 0.92f)
                p.close()
            }
            "rect" -> p.addRect(b, Path.Direction.CW)
            "pill" -> {
                val r = h / 2f
                p.addRoundRect(b, r, r, Path.Direction.CW)
            }
            "diamond" -> {
                p.moveTo(cx, b.top)
                p.lineTo(b.right, cy)
                p.lineTo(cx, b.bottom)
                p.lineTo(b.left, cy)
                p.close()
            }
            "hexagon" -> {
                p.moveTo(b.left + w * 0.24f, b.top)
                p.lineTo(b.left + w * 0.76f, b.top)
                p.lineTo(b.right, cy)
                p.lineTo(b.left + w * 0.76f, b.bottom)
                p.lineTo(b.left + w * 0.24f, b.bottom)
                p.lineTo(b.left, cy)
                p.close()
            }
            "trapezoid" -> {
                p.moveTo(b.left + w * 0.14f, b.top)
                p.lineTo(b.left + w * 0.86f, b.top)
                p.lineTo(b.right, b.bottom)
                p.lineTo(b.left, b.bottom)
                p.close()
            }
            "parallelogram" -> {
                p.moveTo(b.left + w * 0.16f, b.top)
                p.lineTo(b.right, b.top)
                p.lineTo(b.left + w * 0.84f, b.bottom)
                p.lineTo(b.left, b.bottom)
                p.close()
            }
            "arch" -> {
                val r = w / 2f
                val rb = m * 0.06f
                p.addRoundRect(b, floatArrayOf(r, r, r, r, rb, rb, rb, rb), Path.Direction.CW)
            }
            "bookmark" -> {
                p.moveTo(b.left, b.top)
                p.lineTo(b.right, b.top)
                p.lineTo(b.right, b.bottom)
                p.lineTo(cx, b.top + h * 0.80f)
                p.lineTo(b.left, b.bottom)
                p.close()
            }
            "dogear" -> {
                p.moveTo(b.left, b.top)
                p.lineTo(b.left + w * 0.76f, b.top)
                p.lineTo(b.right, b.top + h * 0.24f)
                p.lineTo(b.right, b.bottom)
                p.lineTo(b.left, b.bottom)
                p.close()
            }
            "bubble" -> {
                val rr = h * 0.26f
                p.addRoundRect(RectF(b.left, b.top, b.right, b.top + h * 0.86f), rr, rr, Path.Direction.CW)
                p.moveTo(b.left + w * 0.16f, b.top + h * 0.70f)
                p.lineTo(b.left + w * 0.32f, b.top + h * 0.70f)
                p.lineTo(b.left + w * 0.16f, b.bottom)
                p.close()
            }
            "stamp" -> {
                val outer = Path()
                val r = m * 0.06f
                outer.addRoundRect(b, r, r, Path.Direction.CW)
                val notches = Path()
                val nr = m * 0.034f
                val step = m * 0.118f
                var x = b.left + step * 0.7f
                while (x < b.right - step * 0.5f) {
                    notches.addOval(x - nr, b.top - nr, x + nr, b.top + nr, Path.Direction.CW)
                    notches.addOval(x - nr, b.bottom - nr, x + nr, b.bottom + nr, Path.Direction.CW)
                    x += step
                }
                var y = b.top + step * 0.7f
                while (y < b.bottom - step * 0.5f) {
                    notches.addOval(b.left - nr, y - nr, b.left + nr, y + nr, Path.Direction.CW)
                    notches.addOval(b.right - nr, y - nr, b.right + nr, y + nr, Path.Direction.CW)
                    y += step
                }
                val out = Path()
                if (out.op(outer, notches, Path.Op.DIFFERENCE)) return out
                return outer
            }
            else -> {
                val r = m * 0.25f
                p.addRoundRect(b, r, r, Path.Direction.CW)
            }
        }
        return p
    }

    override fun setAlpha(alpha: Int) {
        alphaMul = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** 文件夹按钮 · 尺寸与字号的公共口径（主界面与设置页共用） */
object FolderStyle {

    /** 形状占位尺寸（px）：basePx = 尺寸档换算成 px；textPx = 文字量宽（宽随文字的两种形状用） */
    fun footprint(shape: String, basePx: Float, textPx: Int): IntArray {
        return when (shape) {
            "rect" -> intArrayOf((basePx * 0.62f).toInt(), basePx.toInt())
            "pill" -> intArrayOf(
                maxOf(textPx + (basePx * 0.34f).toInt(), basePx.toInt()),
                (basePx * 0.60f).toInt()
            )
            "parallelogram" -> intArrayOf(
                maxOf((basePx * 1.30f).toInt(), textPx + (basePx * 0.40f).toInt()),
                (basePx * 0.72f).toInt()
            )
            "arch" -> intArrayOf((basePx * 0.86f).toInt(), (basePx * 1.04f).toInt())
            "bookmark" -> intArrayOf((basePx * 0.72f).toInt(), (basePx * 1.10f).toInt())
            "bubble" -> intArrayOf(
                maxOf((basePx * 1.08f).toInt(), textPx + (basePx * 0.24f).toInt()),
                (basePx * 0.92f).toInt()
            )
            "stamp" -> intArrayOf((basePx * 1.12f).toInt(), (basePx * 0.88f).toInt())
            else -> intArrayOf(basePx.toInt(), basePx.toInt())
        }
    }

    /** 名字字号（px）：按形状取比例 · 与字数无关（恒定；放不下的由省略号兜底） */
    fun fontPx(basePx: Float, shape: String, name: String): Float {
        val ratio = when (shape) {
            "bar" -> 0.29f
            "triangle" -> 0.30f
            "diamond" -> 0.26f
            "arch" -> 0.26f
            "stack" -> 0.27f
            "stamp" -> 0.27f
            "rect" -> 0.28f
            "parallelogram" -> 0.27f
            "pill" -> 0.30f
            "bookmark" -> 0.30f
            "hexagon" -> 0.30f
            "trapezoid" -> 0.30f
            "dogear" -> 0.31f
            "bubble" -> 0.31f
            else -> 0.32f
        }
        return basePx * ratio
    }

    /** 文本量宽（px） */
    fun measureText(text: String, px: Float): Int {
        val tp = android.graphics.Paint()
        tp.typeface = android.graphics.Typeface.create("serif", android.graphics.Typeface.NORMAL)
        tp.textSize = px
        return tp.measureText(text).toInt()
    }

    /** 在不超过 maxW 的前提下，尽量用 startPx；放不下就逐档缩小（保证标题全部显示） */
    fun fitTextPx(text: String, startPx: Float, maxW: Int): Float {
        if (maxW <= 0) return 6f
        var px = startPx.coerceAtLeast(6f)
        var guard = 0
        while (px > 6f && measureText(text, px) > maxW && guard++ < 60) px *= 0.92f
        return px.coerceAtLeast(6f)
    }

    /**
     * 最后一道保险：字号缩到 6px 仍放不下（超长标题 / 极窄块）时，
     * 用水平压缩把**整个标题**塞进去，而不是让它被 View 裁掉。
     *
     * 返回值直接赋给 TextView.textScaleX；正常标题返回 1f，完全不影响观感。
     */
    fun fitTextScale(text: String, px: Float, maxW: Int): Float {
        if (maxW <= 0 || text.isEmpty()) return 1f
        val measured = measureText(text, px)
        if (measured <= maxW || measured <= 0) return 1f
        return (maxW.toFloat() / measured).coerceIn(0.55f, 1f)
    }

    /**
     * 自定义形状（圆 / 方 / 菱形…）的占位：
     * 形状本身统一放进一个**正方形**（不再让 rect/pill 的宽高比把图标拉成不同大小），
     * 名字放到下方一行，所以长名字也能完整显示。
     */
    fun iconFootprint(basePx: Float, shape: String, name: String): IntArray {
        val side = basePx.toInt().coerceAtLeast(1)
        val labelPx = (basePx * 0.24f).coerceAtLeast(10f)
        val labelW = measureText(name, labelPx) + (basePx * 0.16f).toInt()
        val labelH = (labelPx * 2.5f).toInt() + (basePx * 0.04f).toInt()
        return intArrayOf(maxOf(side, labelW), side + labelH)
    }

    // ★★ 长条的"占用"——**唯一来源**：
    //   barFootprint（算块该多宽）和 makeFolderBlock（实际摆内边距与计数）**都从这里取**。
    //   原来 barFootprint 里写的是个魔数 0.62f，而实际吃掉 0.42+0.30+0.24 = 0.96f ✗
    //   → 名字实际拿到的宽度 = 测宽 − 0.34·base ≈ **少掉一个多汉字**（用户实测："只显示两个字"）。
    //   病根还是那句话：**同一个量在两处各写一遍，迟早对不上。**
    const val BAR_PAD_L = 0.42f
    const val BAR_PAD_R = 0.30f
    const val BAR_COUNT = 0.26f      // 两位计数（0.19·base 字号 ×2 + letterSpacing）的余量

    /** 长条占位（宽随文字；不再预留右侧数字计数位） */
    fun barFootprint(basePx: Float, name: String): IntArray {
        val h = (basePx * 0.88f).toInt()
        val chrome = (basePx * (BAR_PAD_L + BAR_PAD_R)).toInt()
        val w = measureText(name, fontPx(basePx, "bar", name)) + chrome
        return intArrayOf(maxOf(w, (basePx * 1.2f).toInt()), h)
    }

    /** 自动文字色：浅底 → 墨色；深底 → 纸白。（fill == 0：素笺，用墨色） */
    fun textColor(fill: Int): Int {
        if (fill == 0) return 0xFF23201A.toInt()
        val r = (fill shr 16) and 0xFF
        val g = (fill shr 8) and 0xFF
        val b = fill and 0xFF
        val lum = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
        return if (lum > 0.62) 0xFF23201A.toInt() else 0xFFFFFDF7.toInt()
    }
}
