package com.sideroca.shinian

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.text.style.ReplacementSpan
import java.io.File

/**
 * 正文里的动态图（GIF / 动态 WebP / APNG）。
 * - API 28+：ImageDecoder -> AnimatedImageDrawable / AnimatedWebP等，按帧播放；
 * - API 26–27：退回 BitmapFactory 静态首帧（不崩，跨系统兼容）。
 * 与图片一样属于 FlowElementSpan：可随文 / 左浮 / 右浮 / 居中，宽度可调、可序列化。
 */
class FlowGifSpan(
    val path: String,
    var widthPx: Int,
    var mode: String = Doc.FloatMode.INLINE,
    var lines: Float = 0f,
    private val host: Drawable.Callback? = null,
    x: Float? = null,
    y: Float? = null,
    shape: String = MediaShape.RECT,
    shapeRadius: Float = 0f
) : ReplacementSpan(), FlowElementSpan {

    private var explicitX: Float = x ?: -1f
    private var explicitY: Float = y ?: -1f
    private var shapeName: String = shape
    private var cornerRadius: Float = shapeRadius

    private var drawable: Drawable? = null
    private var intrinsicW: Int = 1
    private var intrinsicH: Int = 1
    private var started = false

    init {
        load()
    }

    private fun load() {
        val f = File(path)
        if (!f.exists() || f.length() <= 0L) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                val src = android.graphics.ImageDecoder.createSource(f)
                val d = android.graphics.ImageDecoder.decodeDrawable(src)
                drawable = d
                intrinsicW = d.intrinsicWidth.coerceAtLeast(1)
                intrinsicH = d.intrinsicHeight.coerceAtLeast(1)
                if (host != null) {
                    d.callback = host
                    if (d is android.graphics.drawable.AnimatedImageDrawable) {
                        d.repeatCount = android.graphics.drawable.AnimatedImageDrawable.REPEAT_INFINITE
                        d.start()
                        started = true
                    }
                }
                return
            } catch (_: Throwable) {
            }
        }
        val bmp = BitmapFactory.decodeFile(path)
        if (bmp != null) {
            val d = BitmapDrawable(android.content.res.Resources.getSystem(), bmp)
            drawable = d
            intrinsicW = bmp.width.coerceAtLeast(1)
            intrinsicH = bmp.height.coerceAtLeast(1)
            if (host != null) d.callback = host
        }
    }

    fun bindHost(cb: Drawable.Callback?) {
        val d = drawable ?: return
        if (cb != null) {
            d.callback = cb
            if (d is android.graphics.drawable.AnimatedImageDrawable && !started) {
                try { d.repeatCount = android.graphics.drawable.AnimatedImageDrawable.REPEAT_INFINITE; d.start(); started = true } catch (_: Throwable) {}
            }
        }
    }

    fun stop() {
        try { (drawable as? android.graphics.drawable.AnimatedImageDrawable)?.stop() } catch (_: Throwable) {}
        started = false
    }

    private fun targetHeight(): Int =
        (widthPx.toFloat() * intrinsicH / intrinsicW.coerceAtLeast(1)).toInt().coerceAtLeast(1)

    fun aspectRatio(): Float = intrinsicH.toFloat() / intrinsicW.coerceAtLeast(1)
    fun mediaSize(): Pair<Int, Int> = intrinsicW.coerceAtLeast(1) to intrinsicH.coerceAtLeast(1)

    override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        val h = targetHeight()
        if (fm != null) {
            val half = (h + 1) / 2
            val pf = paint.fontMetricsInt
            fm.ascent = minOf(pf.ascent, -half)
            fm.descent = maxOf(pf.descent, h - half)
            fm.top = fm.ascent
            fm.bottom = fm.descent
        }
        return widthPx
    }

    override fun draw(canvas: Canvas, text: CharSequence?, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
        val h = targetHeight()
        drawFlow(canvas, x, (y - (h + 1) / 2).toFloat(), x + widthPx, (y - (h + 1) / 2f) + h, paint)
    }

    override fun flowKind(): String = "gif"
    override fun flowMode(): String = mode
    override fun flowWidthPx(): Float = widthPx.toFloat()
    override fun flowHeightPx(): Float = targetHeight().toFloat()
    override fun flowSetWidthPx(px: Float) { widthPx = px.toInt().coerceAtLeast(1) }
    override fun flowSetMode(mode: String) { this.mode = mode }
    override fun flowHasExplicitPlacement(): Boolean = explicitX >= 0f && explicitY >= 0f
    override fun flowX(): Float = explicitX
    override fun flowY(): Float = explicitY
    override fun flowSetPlacement(x: Float, y: Float) { explicitX = x; explicitY = y }
    override fun flowShape(): String = shapeName
    override fun flowShapeRadius(): Float = cornerRadius
    override fun flowSetShape(shape: String, radius: Float) { shapeName = shape; cornerRadius = radius }

    override fun drawFlow(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float, paint: Paint?) {
        val d = drawable ?: return
        if (right <= left || bottom <= top) return
        if (host != null && d.callback !== host) d.callback = host
        d.setBounds(left.toInt(), top.toInt(), right.toInt(), bottom.toInt())
        val save = canvas.save()
        MediaShape.clip(canvas, left, top, right, bottom, shapeName, cornerRadius)
        d.draw(canvas)
        canvas.restoreToCount(save)
    }
}
