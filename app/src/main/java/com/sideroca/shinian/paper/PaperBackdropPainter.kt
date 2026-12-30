package com.sideroca.shinian.paper
import com.sideroca.shinian.*

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.Layout
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.widget.TextView
import kotlin.math.max

/**
 * 可读性「局部纸底（方案①）」的公共绘制：
 *  - 正文 NoteEditText 与标题 PaperTitleEditText 共用同一套采样/羽化，保证观感一致；
 *  - 按当前行窗口坐标映射到壁纸 centerCrop，取 5×3 采样判断 WCAG 对比度；
 *  - 只给低于阈值的行垫局部纸底，不做整页遮罩/组合方案。
 */
internal object PaperBackdropPainter {

    fun withAlpha(c: Int, a: Int): Int =
        (c and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)

    fun lumOf(c: Int): Float {
        val r = ((c shr 16) and 0xFF) / 255f
        val g = ((c shr 8) and 0xFF) / 255f
        val b = (c and 0xFF) / 255f
        fun lin(x: Float): Float =
            if (x <= 0.04045f) x / 12.92f
            else Math.pow(((x + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
        return 0.2126f * lin(r) + 0.7152f * lin(g) + 0.0722f * lin(b)
    }

    fun contrastLum(l1: Float, l2: Float): Float {
        val hi = max(l1, l2)
        val lo = minOf(l1, l2)
        return (hi + 0.05f) / (lo + 0.05f)
    }

    fun drawFeathered(
        canvas: Canvas, r: RectF, color: Int, alpha: Int, heightPct: Int, d: Float
    ) {
        if (alpha <= 0) return
        val extraY = (0.5f + heightPct.coerceIn(0, 100) * 0.15f) * d
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val outer = RectF(r).apply { inset(-8f * d, -(extraY + 2.5f * d)) }
        val outerR = minOf(outer.height() / 2f, 8f * d + extraY * 0.8f)
        p.color = withAlpha(color, (alpha * 0.24f).toInt())
        canvas.drawRoundRect(outer, outerR, outerR, p)
        val mid = RectF(r).apply { inset(-4f * d, -(extraY * 0.65f + d)) }
        val midR = minOf(mid.height() / 2f, 6f * d + extraY * 0.65f)
        p.color = withAlpha(color, (alpha * 0.52f).toInt())
        canvas.drawRoundRect(mid, midR, midR, p)
        val inner = RectF(r).apply { inset(-d, -extraY) }
        val innerR = minOf(inner.height() / 2f, 5f * d + extraY * 0.8f)
        p.color = withAlpha(color, alpha)
        canvas.drawRoundRect(inner, innerR, innerR, p)
    }

    /**
     * 调用前 canvas 已 translate 到 Layout 坐标系（totalPaddingLeft - scrollX, totalPaddingTop - scrollY）。
     */
    fun drawAuto(
        canvas: Canvas,
        view: TextView,
        lay: Layout,
        chars: CharSequence,
        bmp: Bitmap?,
        baseColor: Int,
        scrimPct: Int,
        d: Float
    ) {
        if (bmp == null || bmp.isRecycled || bmp.width <= 0 || bmp.height <= 0) return
        if (lay.lineCount <= 0 || chars.isEmpty()) return
        val colorPref = Settings.paperVeilColor()
        val color = if (colorPref == 0) Settings.paperColor("note") else colorPref
        val heightPct = Settings.paperVeilHeight()
        val str = Settings.paperVeilStrength() / 100f
        val threshold = Settings.paperVeilThresholdX10() / 10f
        val scrimA = scrimPct.coerceIn(0, 100) / 100f
        val paperLum = lumOf(baseColor)
        val respectColor = Settings.paperRespectCustomColor()
        val baseTextColor = view.currentTextColor
        val loc = IntArray(2)
        view.getLocationInWindow(loc)
        val root = view.rootView
        val rw = if (root != null && root.width > 0) root.width else view.width
        val rh = if (root != null && root.height > 0) root.height else view.height
        if (rw <= 0 || rh <= 0) return
        val sc = max(rw.toFloat() / bmp.width, rh.toFloat() / bmp.height)
        val offX = (rw - bmp.width * sc) / 2f
        val offY = (rh - bmp.height * sc) / 2f
        val lums = FloatArray(15)
        val padL = view.totalPaddingLeft
        val padT = view.totalPaddingTop
        val sx = view.scrollX
        val sy = view.scrollY
        // ★ 以「自然段」为单位：一个自然段的多行只画一整块纸底，
        //   不再每行各画一块羽化阴影（否则行与行之间的半透明阴影会叠出奇怪的深色带）。
        var line = 0
        while (line < lay.lineCount) {
            val pStart = line
            var pEnd = line
            while (pEnd + 1 < lay.lineCount) {
                val rawEnd = lay.getLineEnd(pEnd)
                val endsPara = rawEnd > 0 && rawEnd <= chars.length &&
                    (chars[rawEnd - 1] == '\n' || chars[rawEnd - 1] == '\r')
                if (endsPara) break
                pEnd++
            }
            // 手动纸底优先、选区排除优先：整段不再自动叠纸底（避免手设/自设被自动纸底重复覆盖）
            if (chars is Spanned) {
                val a = lay.getLineStart(pStart)
                val b = lay.getLineEnd(pEnd)
                if (a < b) {
                    if (chars.getSpans(a, b, PaperAutoExcludeSpan::class.java).isNotEmpty() ||
                        chars.getSpans(a, b, PaperBackdropSpan::class.java).isNotEmpty()
                    ) {
                        line = pEnd + 1
                        continue
                    }
                }
            }
            var hasText = false
            var left = Float.MAX_VALUE
            var right = -Float.MAX_VALUE
            var top = 0f
            var bottom = 0f
            var maxEffect = 0f
            for (l in pStart..pEnd) {
                val st = lay.getLineStart(l)
                val en = lay.getLineEnd(l)
                if (st < 0 || en <= st || en > chars.length) continue
                val raw = chars.subSequence(st, en).toString().trimEnd('\n', '\r')
                if (raw.isBlank()) continue
                val x1 = lay.getLineLeft(l)
                val x2 = lay.getLineRight(l)
                if (x2 <= x1) continue
                val y1 = lay.getLineTop(l).toFloat()
                val y2 = lay.getLineBottom(l, false).toFloat()
                if (!hasText) {
                    hasText = true
                    left = x1; right = x2; top = y1; bottom = y2
                } else {
                    if (x1 < left) left = x1
                    if (x2 > right) right = x2
                    if (y2 > bottom) bottom = y2
                }
                // 这一行在壁纸上的对比度 → 需要的纸底强度
                var idx = 0
                var sum = 0f
                for (gy in 0..2) {
                    for (gx in 0..4) {
                        val lx = x1 + (gx + 0.5f) * (x2 - x1) / 5f
                        val ly = y1 + (gy + 0.5f) * (y2 - y1) / 3f
                        val wx = loc[0] + padL + lx - sx
                        val wy = loc[1] + padT + ly - sy
                        val bx = ((wx - offX) / sc).toInt().coerceIn(0, bmp.width - 1)
                        val by = ((wy - offY) / sc).toInt().coerceIn(0, bmp.height - 1)
                        var lum = lumOf(bmp.getPixel(bx, by))
                        lum = lum * (1f - scrimA) + paperLum * scrimA
                        lums[idx++] = lum
                        sum += lum
                    }
                }
                val avg = if (idx > 0) sum / idx else paperLum
                lums.sort()
                val lo = lums[(idx * 0.15f).toInt().coerceIn(0, idx - 1)]
                val hi = lums[(idx * 0.85f).toInt().coerceIn(0, idx - 1)]
                // 根据这一段里每个实际字色分别判断对比度：用户把某段改成白色等自定义字色后，
                // 只要该颜色在背景上够清楚，就不会再给它垫自动纸底（不再只看整篇默认字色）
                val colors = lineColors(chars, st, en, baseTextColor, respectColor)
                for (tc in colors) {
                    val textLum = lumOf(tc)
                    val worst = if (textLum <= avg) lo else hi
                    val cont = contrastLum(textLum, worst)
                    val need = if (cont < threshold) ((threshold - cont) / threshold).coerceIn(0f, 1f) else 0f
                    val effect = (need * str).coerceIn(0f, 1f)
                    if (effect > maxEffect) maxEffect = effect
                }
            }
            if (hasText && maxEffect > 0.01f) {
                drawFeathered(
                    canvas, RectF(left, top, right, bottom), color,
                    (255 * maxEffect * 0.8f).toInt().coerceIn(0, 255), heightPct, d
                )
            }
            line = pEnd + 1
        }
    }

    /** 取一行里实际用到的字色（自定义字色 / 引用灰 / 未覆盖部分的默认字色） */
    private fun lineColors(
        chars: CharSequence, st: Int, en: Int, base: Int, respect: Boolean
    ): IntArray {
        if (!respect || chars !is Spanned) return intArrayOf(base)
        val len = en - st
        if (len <= 0) return intArrayOf(base)
        val covered = BooleanArray(len)
        val set = LinkedHashSet<Int>()
        fun add(color: Int, s: Int, e: Int) {
            val a = max(st, s)
            val b = minOf(en, e)
            if (b <= a) return
            set.add(color)
            for (i in a until b) covered[i - st] = true
        }
        for (sp in chars.getSpans(st, en, TextColorSpan::class.java)) {
            add(sp.color, chars.getSpanStart(sp), chars.getSpanEnd(sp))
        }
        for (sp in chars.getSpans(st, en, QuoteTextSpan::class.java)) {
            add(RichText.QUOTE_TEXT, chars.getSpanStart(sp), chars.getSpanEnd(sp))
        }
        for (sp in chars.getSpans(st, en, ForegroundColorSpan::class.java)) {
            add(sp.foregroundColor, chars.getSpanStart(sp), chars.getSpanEnd(sp))
        }
        for (i in 0 until len) {
            if (!covered[i] && !chars[st + i].isWhitespace()) {
                set.add(base)
                break
            }
        }
        if (set.isEmpty()) set.add(base)
        return set.toIntArray()
    }
}
