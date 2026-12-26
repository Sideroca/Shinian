package com.sideroca.shinian

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.style.ReplacementSpan

/**
 * 折叠标记：把一段文字折成一行。
 *
 * 正文里只留**一个占位字符**（[RichText.FOLD_MARK]），被折起来的原文**挂在这个 span 上**。
 *
 * 为什么不另存一个 `folds` 数组：那是"按位置对应"的，用户在任何地方增删一个字都会让后面全体错位。
 * 挂在 span 上则天然跟着文字走 —— 这是这个项目里**第三次用同一招**
 * （① 图片元数据挂 IMG span ② 行内判定收成一处 ③ 折叠原文挂 FoldSpan）。
 *
 * 渲染用 [ReplacementSpan]：它能让这一个字符"变成别的东西"（这里是一颗胶囊按钮）。
 */
class FoldSpan(
    /** 被折起来的内容。
     *  ★ 必须是**富文本** —— 里面可能有图片 / 加粗 / 引用。
     *    只存文字的话，展开后图片会退化成 U+FFFC 占位符（显示成一个写着 OBJ 的框）。 */
    var hidden: CharSequence,
    private val density: Float
) : ReplacementSpan() {

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    private val ink = 0xFF6E6350.toInt()
    private val bg = 0x1F8D8370
    private val line = 0x4D8D8370

    /**
     * 藏了几行。
     * 注意：折叠是**从第一行的行尾**开始的，所以 hidden 常常以 `\n` 打头 ——
     * 那是第一行的行尾符，不算一行，要剥掉再数。
     */
    fun lines(): Int {
        val s = hidden.toString()
        val body = if (s.startsWith("\n")) s.substring(1) else s
        return if (body.isEmpty()) 1 else body.count { it == '\n' } + 1
    }

    fun label(): String {
        val n = lines()
        return when (Settings.foldLabelStyle()) {
            1 -> "… $n 行"
            2 -> "折叠 $n 行"
            else -> "▸ $n 行"
        }
    }

    private fun a(c: Int, pct: Int): Int {
        val al = ((c ushr 24) and 0xFF) * pct.coerceIn(0, 100) / 100
        return (c and 0x00FFFFFF) or (al.coerceIn(0, 255) shl 24)
    }

    private fun chipH(fs: Float) = fs * 1.5f

    override fun getSize(
        paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?
    ): Int {
        val fs = paint.textSize
        p.typeface = paint.typeface
        p.textSize = fs * 0.84f
        val w = p.measureText(label()) + fs * 1.7f
        // 注意：**不动 fm** —— 折叠标记要待在一行正常的行高里，不能把行撑高
        return w.toInt().coerceAtLeast((fs * 2.2f).toInt())
    }

    override fun draw(
        canvas: Canvas, text: CharSequence?, start: Int, end: Int,
        x: Float, top: Int, y: Int, bottom: Int, paint: Paint
    ) {
        val fs = paint.textSize
        val w = getSize(paint, text, start, end, null).toFloat()
        // ★ 胶囊高度**夹在行盒里**、并在行盒内垂直居中。
        //   否则胶囊(1.5fs)比行盒(≈1.2fs)还高，会顶到上一行去。（子代理抓到的坑）
        val lineH = (bottom - top).toFloat().coerceAtLeast(fs)
        val h = minOf(chipH(fs), lineH * 0.86f)
        val ty = top + (lineH - h) / 2f
        val r = RectF(x, ty, x + w, ty + h)

        val alphaPct = Settings.foldChipAlphaPct()
        p.typeface = paint.typeface
        p.style = Paint.Style.FILL
        p.color = a(bg, alphaPct)
        canvas.drawRoundRect(r, h / 2f, h / 2f, p)

        p.style = Paint.Style.STROKE
        p.strokeWidth = density
        p.color = a(line, alphaPct)
        canvas.drawRoundRect(r, h / 2f, h / 2f, p)

        p.style = Paint.Style.FILL
        p.color = a(ink, alphaPct)
        p.textSize = fs * 0.84f
        val baseline = r.centerY() - (p.descent() + p.ascent()) / 2f
        canvas.drawText(label(), x + fs * 0.85f, baseline, p)
    }
}
