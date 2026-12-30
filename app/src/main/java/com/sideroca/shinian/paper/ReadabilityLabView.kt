package com.sideroca.shinian.paper
import com.sideroca.shinian.*

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.AttributeSet
import android.view.View
import kotlin.math.max

/**
 * 可读性实验室的预览画布（不会碰任何正式笔记数据）。
 * 四种模式：
 *  0 局部纸色羽化垫底
 *  1 自动微调文字明度（保留色相，不切纯黑/纯白）
 *  2 极轻字影 / 描边
 *  3 组合（三种叠加，幅度收敛）
 */
class ReadabilityLabView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var bitmap: Bitmap? = null
        set(v) { field = v; invalidate(); postStats() }
    /** 0..3 */
    var mode: Int = 0
        set(v) { field = v.coerceIn(0, 3); invalidate(); postStats() }
    /** 0..100 */
    var strength: Int = 70
        set(v) { field = v.coerceIn(0, 100); invalidate(); postStats() }
    /** 目标对比度（WCAG 2.x），例如 4.5f */
    var threshold: Float = 4.5f
        set(v) { field = v.coerceIn(2.0f, 8.0f); invalidate(); postStats() }

    var onStats: ((total: Int, flagged: Int) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val scaled = resources.displayMetrics.scaledDensity
    private fun dp(v: Float): Float = v * density

    private val basePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 14f * scaled
        color = Themes.color(context, R.attr.cNoteInk)
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val paperColor = Settings.paperColor("note")

    /** 局部纸底的颜色（默认笔记纸色，可在实验室里换成任意颜色；与正式版共用设置） */
    var veilColor: Int = Settings.paperVeilColor().let { if (it == 0) paperColor else it }
        set(v) { field = v; invalidate() }

    /** 局部纸底的高度：0=贴着文字，100=高气泡（RikkaHub 气泡那种上下留白） */
    var veilHeight: Int = Settings.paperVeilHeight()
        set(v) { field = v.coerceIn(0, 100); invalidate() }

    private var layout: StaticLayout? = null
    private var layoutW = -1
    private var bgScale = 1f
    private var bgOffX = 0f
    private var bgOffY = 0f
    private var lastTotal = -1
    private var lastFlagged = -1

    private val sampleText = (
        "下雨天的窗边，字落在浅色的云上会变得很难看清。\n" +
        "这一段经过深色的山影，深灰字几乎融进背景里。\n" +
        "如果只在难辨认的行下面垫一层羽化纸色，其他文字保持原样，会不会比整页遮罩更自然？\n" +
        "自动调整明度只把字轻轻压深或提亮一点点，不换成纯黑或纯白。\n" +
        "字影和细描边只在背景纹理复杂的地方出现，安静的行仍然干净。\n" +
        "这一页用来对比四种方式：局部纸底 / 自动调明度 / 字影描边 / 组合。\n" +
        "窗外有风，纸上有字。愿每一行都能被安静地看见。\n"
        )

    private fun rebuildLayout(w: Int) {
        if (w <= 0) {
            layout = null
            return
        }
        val avail = (w - dp(40f)).toInt().coerceAtLeast(1)
        layout = StaticLayout.Builder.obtain(sampleText, 0, sampleText.length, basePaint, avail)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(dp(7f), 1f)
            .setIncludePad(false)
            .build()
        layoutW = w
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w != layoutW) {
            rebuildLayout(w)
            postStats()
        }
    }

    private fun postStats() {
        val lay = layout ?: return
        val (total, flagged) = computeStats(lay, width, height)
        if (total != lastTotal || flagged != lastFlagged) {
            lastTotal = total
            lastFlagged = flagged
            onStats?.invoke(total, flagged)
        }
    }

    private fun computeStats(lay: StaticLayout, w: Int, h: Int): Pair<Int, Int> {
        if (w <= 0 || h <= 0) return Pair(0, 0)
        prepareBackgroundTransform(w, h)
        var total = 0
        var flagged = 0
        val pt = dp(20f)
        val top = dp(28f)
        for (i in 0 until lay.lineCount) {
            val raw = sampleText.substring(lay.getLineStart(i), lay.getLineEnd(i)).trimEnd('\n')
            if (raw.isBlank()) continue
            total++
            val r = lineRect(lay, i, pt, top)
            val bg = sampleBackground(r)
            if (contrastLum(lumOf(basePaint.color), bg.worstLum) < threshold) flagged++
        }
        return Pair(total, flagged)
    }

    private fun prepareBackgroundTransform(w: Int, h: Int) {
        val bmp = bitmap
        if (bmp != null && !bmp.isRecycled && bmp.width > 0 && bmp.height > 0) {
            bgScale = max(w.toFloat() / bmp.width, h.toFloat() / bmp.height)
            val dw = bmp.width * bgScale
            val dh = bmp.height * bgScale
            bgOffX = (w - dw) / 2f
            bgOffY = (h - dh) / 2f
        }
    }

    private fun lineRect(lay: StaticLayout, i: Int, padX: Float, top: Float): RectF {
        val x1 = padX + lay.getLineLeft(i)
        val x2 = padX + lay.getLineRight(i)
        val y1 = top + lay.getLineTop(i)
        val y2 = top + lay.getLineBottom(i)
        return RectF(minOf(x1, x2), y1, maxOf(x1, x2), y2)
    }

    private class BgSample(val avgLum: Float, val worstLum: Float)

    private fun sampleBackground(r: RectF): BgSample {
        val bmp = bitmap
        if (bmp == null || bmp.isRecycled) {
            val l = lumOf(paperColor)
            return BgSample(l, l)
        }
        val lums = FloatArray(15)
        var sumL = 0f
        var idx = 0
        for (gy in 0..2) {
            for (gx in 0..4) {
                val vx = r.left + (gx + 0.5f) * r.width() / 5f
                val vy = r.top + (gy + 0.5f) * r.height() / 3f
                val bx = ((vx - bgOffX) / bgScale).toInt().coerceIn(0, bmp.width - 1)
                val by = ((vy - bgOffY) / bgScale).toInt().coerceIn(0, bmp.height - 1)
                val l = lumOf(bmp.getPixel(bx, by))
                lums[idx++] = l
                sumL += l
            }
        }
        val avg = sumL / idx
        lums.sort()
        val textLum = lumOf(basePaint.color)
        // 深字最怕深背景（取偏暗分位），浅字最怕亮背景（取偏亮分位）
        val worst = if (textLum <= avg) lums[(idx * 0.15f).toInt().coerceIn(0, idx - 1)]
        else lums[(idx * 0.85f).toInt().coerceIn(0, idx - 1)]
        return BgSample(avg, worst)
    }

    private fun lumOf(c: Int): Float {
        val r = ((c shr 16) and 0xFF) / 255f
        val g = ((c shr 8) and 0xFF) / 255f
        val b = (c and 0xFF) / 255f
        fun lin(x: Float): Float =
            if (x <= 0.04045f) x / 12.92f else Math.pow(((x + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
        return 0.2126f * lin(r) + 0.7152f * lin(g) + 0.0722f * lin(b)
    }

    private fun contrastLum(l1: Float, l2: Float): Float {
        val hi = maxOf(l1, l2)
        val lo = minOf(l1, l2)
        return (hi + 0.05f) / (lo + 0.05f)
    }

    private fun withAlpha(c: Int, a: Int): Int =
        (c and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)

    private fun adjustValue(base: Int, darken: Boolean, f: Float): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(base, hsv)
        hsv[2] = if (darken) hsv[2] * (1f - f)
        else hsv[2] + (1f - hsv[2]) * f
        return Color.HSVToColor(Color.alpha(base), hsv)
    }

    private fun featheredBackdrop(canvas: Canvas, r: RectF, alpha: Int) {
        if (alpha <= 0) return
        val color = veilColor
        val extraY = dp(0.5f + veilHeight.coerceIn(0, 100) * 0.15f)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val outer = RectF(r).apply { inset(-dp(8f), -(extraY + dp(2.5f))) }
        val outerR = minOf(outer.height() / 2f, dp(8f) + extraY * 0.8f)
        p.color = withAlpha(color, (alpha * 0.24f).toInt())
        canvas.drawRoundRect(outer, outerR, outerR, p)
        val mid = RectF(r).apply { inset(-dp(4f), -(extraY * 0.65f + dp(1f))) }
        val midR = minOf(mid.height() / 2f, dp(6f) + extraY * 0.65f)
        p.color = withAlpha(color, (alpha * 0.52f).toInt())
        canvas.drawRoundRect(mid, midR, midR, p)
        val inner = RectF(r).apply { inset(-dp(1f), -extraY) }
        val innerR = minOf(inner.height() / 2f, dp(5f) + extraY * 0.8f)
        p.color = withAlpha(color, alpha)
        canvas.drawRoundRect(inner, innerR, innerR, p)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return
        val bmp = bitmap
        prepareBackgroundTransform(w, h)
        if (bmp != null && !bmp.isRecycled) {
            val dw = bmp.width * bgScale
            val dh = bmp.height * bgScale
            canvas.drawBitmap(bmp, null, RectF(bgOffX, bgOffY, bgOffX + dw, bgOffY + dh), null)
        } else {
            canvas.drawColor(Themes.color(context, R.attr.cBg))
        }
        if (layout == null || layoutW != w) rebuildLayout(w)
        val lay = layout ?: return
        val padX = dp(20f)
        val top = dp(28f)
        val baseColor = basePaint.color
        val baseLum = lumOf(baseColor)
        val str = strength / 100f
        val fill = Paint(basePaint)
        val stroke = Paint(basePaint)
        var total = 0
        var flagged = 0

        for (i in 0 until lay.lineCount) {
            val st = lay.getLineStart(i)
            val en = lay.getLineEnd(i)
            val raw = sampleText.substring(st, en).trimEnd('\n')
            if (raw.isBlank()) continue
            total++
            val r = lineRect(lay, i, padX, top)
            val bg = sampleBackground(r)
            val cont = contrastLum(baseLum, bg.worstLum)
            val need = if (cont < threshold) ((threshold - cont) / threshold).coerceIn(0f, 1f) else 0f
            val effect = (need * str).coerceIn(0f, 1f)
            if (need > 0f) flagged++

            val x = padX + lay.getLineLeft(i)
            val baseline = top + lay.getLineBaseline(i)

            if (need > 0f && effect > 0.001f) {
                if (mode == 0 || mode == 3) {
                    val maxA = if (mode == 3) 0.55f else 0.80f
                    featheredBackdrop(
                        canvas, r,
                        (255 * effect * maxA).toInt().coerceIn(0, 255)
                    )
                }
                var drawColor = baseColor
                if (mode == 1 || mode == 3) {
                    val maxF = str * (if (mode == 3) 0.45f else 0.75f)
                    val darken = bg.avgLum > baseLum
                    var f = 0f
                    var chosen = maxF
                    while (f <= maxF + 1e-4f) {
                        val c = adjustValue(baseColor, darken, f)
                        if (contrastLum(lumOf(c), bg.worstLum) >= threshold) {
                            chosen = f
                            break
                        }
                        f += 0.05f
                    }
                    drawColor = adjustValue(baseColor, darken, chosen.coerceIn(0f, maxF))
                }
                if (mode == 2 || mode == 3) {
                    val k = effect * (if (mode == 3) 0.55f else 1f)
                    val halo = if (bg.avgLum > 0.45f) 0xFFFFFFFF.toInt() else 0xFF17140F.toInt()
                    // 轻阴影
                    if (k > 0.05f) {
                        val sh = Paint(fill).apply {
                            color = withAlpha(0xFF000000.toInt(), (90 * k).toInt())
                        }
                        canvas.drawText(raw, x + dp(0.6f), baseline + dp(1.0f), sh)
                    }
                    // 细描边
                    if (k > 0.05f) {
                        stroke.style = Paint.Style.STROKE
                        stroke.strokeJoin = Paint.Join.ROUND
                        stroke.strokeWidth = dp(1.8f) * (0.35f + 0.65f * k)
                        stroke.color = withAlpha(halo, (180 * k).toInt())
                        canvas.drawText(raw, x, baseline, stroke)
                    }
                }
                fill.reset()
                fill.set(basePaint)
                fill.color = drawColor
                canvas.drawText(raw, x, baseline, fill)
            } else {
                fill.reset()
                fill.set(basePaint)
                fill.color = baseColor
                canvas.drawText(raw, x, baseline, fill)
            }
        }
        if (total != lastTotal || flagged != lastFlagged) {
            lastTotal = total
            lastFlagged = flagged
            post { onStats?.invoke(total, flagged) }
        }
    }
}
