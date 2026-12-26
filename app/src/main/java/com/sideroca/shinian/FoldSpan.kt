package com.sideroca.shinian

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.style.ReplacementSpan

/**
 * 折叠标记：把一段文字折成一个 L20 风格的圆角胶囊。
 *
 * 正文里只留**一个占位字符**（[RichText.FOLD_MARK]），被折起来的原文**挂在这个 span 上**；
 * 胶囊里显示用户自定义的标题（[title]）；留空时显示被折叠内容的第一行。
 * 点胶囊展开；长按胶囊修改标题。
 */
class FoldSpan(
    /** 被折起来的内容（富文本，可能含图片/加粗/引用）。 */
    var hidden: CharSequence,
    private val density: Float,
    /** 用户自定义的折叠标题；空串 = 自动显示隐藏内容首行 */
    var title: String = ""
) : ReplacementSpan() {

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()

    // L20 参考色：浅灰蓝胶囊 + 细描边 + 墨色标题/图标/箭头
    private val bgColor = 0xFFF2F5F9.toInt()
    private val strokeColor = 0xFF7B8797.toInt()
    private val inkColor = 0xFF2F3945.toInt()
    private val iconColor = 0xFF5F6B79.toInt()
    private val arrowColor = 0xFF6B7785.toInt()

    private fun alpha(c: Int, pct: Int): Int {
        val al = ((c ushr 24) and 0xFF) * pct.coerceIn(0, 100) / 100
        return (c and 0x00FFFFFF) or (al.coerceIn(0, 255) shl 24)
    }

    /** 藏了几行（剥掉第一行行尾符）。 */
    fun lines(): Int {
        val s = hidden.toString()
        val body = if (s.startsWith("\n")) s.substring(1) else s
        return if (body.isEmpty()) 1 else body.count { it == '\n' } + 1
    }

    /** 当前胶囊标题：优先自定义标题；未填则取隐藏内容的第一行 */
    fun displayTitle(): String {
        val custom = title.replace('\n', ' ').trim()
        if (custom.isNotEmpty()) return custom
        val s = hidden.toString()
        val body = if (s.startsWith("\n")) s.substring(1) else s
        return body.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: ""
    }

    private fun pillHeight(fs: Float): Float = fs * 1.78f

    private fun fittedTitle(paint: Paint, fs: Float, maxW: Float): String {
        var s = displayTitle()
        if (s.isEmpty()) return ""
        tp.typeface = paint.typeface
        tp.textSize = fs * 0.82f
        if (tp.measureText(s) <= maxW) return s
        // 从尾部删到能放下，末尾加省略号
        var cut = s.length
        while (cut > 1) {
            cut--
            val cand = s.substring(0, cut).trimEnd() + "…"
            if (tp.measureText(cand) <= maxW) return cand
        }
        return "…"
    }

    override fun getSize(
        paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?
    ): Int {
        val fs = paint.textSize.coerceAtLeast(1f)
        val h = pillHeight(fs)
        if (fm != null) {
            // 胶囊比普通一行略高：按胶囊上下各留 3dp，撑开这一行的行高（像一张小卡片）
            val centerRel = -fs * 0.34f
            val topRel = (centerRel - h / 2f - density * 3f).toInt()
            val bottomRel = (centerRel + h / 2f + density * 3f).toInt()
            fm.ascent = minOf(fm.ascent, topRel)
            fm.top = minOf(fm.top, fm.ascent)
            fm.descent = maxOf(fm.descent, bottomRel)
            fm.bottom = maxOf(fm.bottom, fm.descent)
        }
        val padL = fs * 0.78f
        val iconW = fs * 0.68f
        val gap1 = fs * 0.44f
        val gap2 = fs * 0.55f
        val arrowW = fs * 0.62f
        val padR = fs * 0.78f
        val titleStr = fittedTitle(paint, fs, fs * 11.5f)
        val tw = if (titleStr.isEmpty()) fs * 2.2f else tp.measureText(titleStr)
        return (padL + iconW + gap1 + tw + gap2 + arrowW + padR)
            .toInt().coerceAtLeast((fs * 5.8f).toInt())
    }

    override fun draw(
        canvas: Canvas, text: CharSequence?, start: Int, end: Int,
        x: Float, top: Int, y: Int, bottom: Int, paint: Paint
    ) {
        val fs = paint.textSize.coerceAtLeast(1f)
        val w = getSize(paint, text, start, end, null).toFloat()
        val h = pillHeight(fs)
        val cy = y - fs * 0.34f
        val left = x
        val right = x + w
        val pct = Settings.foldChipAlphaPct()

        // 胶囊底 + 细描边
        rect.set(left, cy - h / 2f, right, cy + h / 2f)
        val rad = h / 2f
        p.style = Paint.Style.FILL
        p.color = alpha(bgColor, pct)
        p.pathEffect = null
        canvas.drawRoundRect(rect, rad, rad, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = density.coerceAtLeast(1f)
        p.color = alpha(strokeColor, (pct * 0.55f).toInt())
        canvas.drawRoundRect(rect, rad, rad, p)

        // 左侧文档图标（L20 参考：折角页 + 三条线）
        val ix = left + fs * 0.78f
        val iw = fs * 0.66f
        val ih = fs * 0.80f
        val iTop = cy - ih / 2f
        val cut = iw * 0.34f
        val corner = iw * 0.14f
        path.reset()
        path.moveTo(ix, iTop + corner)
        path.quadTo(ix, iTop, ix + corner, iTop)
        path.lineTo(ix + iw - cut, iTop)
        path.lineTo(ix + iw, iTop + cut)
        path.lineTo(ix + iw, iTop + ih - corner)
        path.quadTo(ix + iw, iTop + ih, ix + iw - corner, iTop + ih)
        path.lineTo(ix + corner, iTop + ih)
        path.quadTo(ix, iTop + ih, ix, iTop + ih - corner)
        path.close()
        p.style = Paint.Style.STROKE
        p.strokeWidth = density * 1.25f
        p.strokeJoin = Paint.Join.ROUND
        p.strokeCap = Paint.Cap.ROUND
        p.color = alpha(iconColor, (pct * 0.85f).toInt())
        canvas.drawPath(path, p)
        // 折角
        canvas.drawLine(ix + iw - cut, iTop, ix + iw - cut, iTop + cut, p)
        canvas.drawLine(ix + iw - cut, iTop + cut, ix + iw, iTop + cut, p)
        // 页内三条线
        p.strokeWidth = density * 0.85f
        val lineL = ix + iw * 0.24f
        val lineR = ix + iw * 0.76f
        for (k in 0..2) {
            val ly = iTop + ih * (0.52f + k * 0.15f)
            canvas.drawLine(lineL, ly, lineR, ly, p)
        }

        // 标题
        val titleStr = fittedTitle(paint, fs, fs * 11.5f)
        val tx = ix + iw + fs * 0.44f
        tp.typeface = paint.typeface
        tp.textSize = fs * 0.82f
        tp.color = alpha(inkColor, pct)
        tp.isAntiAlias = true
        val baseline = cy - (tp.descent() + tp.ascent()) / 2f
        if (titleStr.isNotEmpty()) canvas.drawText(titleStr, tx, baseline, tp)

        // 右侧向下箭头
        val acx = right - fs * 0.78f - fs * 0.31f
        val aw = fs * 0.27f
        val ah = fs * 0.34f
        p.style = Paint.Style.STROKE
        p.strokeWidth = density * 1.35f
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        p.color = alpha(arrowColor, (pct * 0.9f).toInt())
        canvas.drawLine(acx, cy - ah, acx, cy + ah, p)
        canvas.drawLine(acx - aw, cy + ah - aw, acx, cy + ah, p)
        canvas.drawLine(acx + aw, cy + ah - aw, acx, cy + ah, p)
    }
}
