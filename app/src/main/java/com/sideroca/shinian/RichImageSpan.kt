package com.sideroca.shinian

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.text.style.ImageSpan

/** 可调宽度的笔记图片：宽度一改，立刻按新宽度排版绘制 */
class RichImageSpan(
    context: Context,
    val bmp: Bitmap,
    val path: String,
    var widthPx: Int,
    /** 排布方式（元数据）：随文 / 左浮 / 右浮 / 居中。由版式层消费。 */
    var mode: String = Doc.FloatMode.INLINE,
    /** 高度，单位「行」；0 = 未知（按 4:3 估）。总纲 四·保险① */
    var lines: Float = 0f,
    x: Float? = null,
    y: Float? = null,
    shape: String = MediaShape.RECT,
    shapeRadius: Float = 0f
) : ImageSpan(BitmapDrawable(context.resources, bmp), ALIGN_BOTTOM), FlowElementSpan {

    private var explicitX: Float = x ?: -1f
    private var explicitY: Float = y ?: -1f
    private var shapeName: String = shape
    private var cornerRadius: Float = shapeRadius

    init {
        // 缩放绘制时开双线性过滤，避免缩小/放大时锯齿或马赛克
        (getDrawable() as? BitmapDrawable)?.setFilterBitmap(true)
    }

    /** 旁排中：收起为 0 尺寸（图片改由 FloatImageSpan 画在左边距） */
    var collapsed = false

    private fun targetHeight(): Int =
        (widthPx.toFloat() * bmp.height / bmp.width).toInt().coerceAtLeast(1)

    override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        if (collapsed) {
            if (fm != null) {
                fm.ascent = 0
                fm.descent = 0
                fm.top = 0
                fm.bottom = 0
            }
            return 0
        }
        val d = super.getDrawable()
        d.setBounds(0, 0, widthPx, targetHeight())
        if (fm != null) {
            // 垂直居中：让基线落在图片的**中线**上。
            // 句子里嵌一张高图时，两侧文字会"穿图而过"，而不是全挤在图的顶部。
            // half 用 (H+1)/2 而不是 H/2：H 为奇数时行高会少 1px、图下沿溢出 1px
            val half = (targetHeight() + 1) / 2
            val pf = paint.fontMetricsInt
            fm.ascent = minOf(pf.ascent, -half)
            fm.descent = maxOf(pf.descent, targetHeight() - half)
            fm.top = fm.ascent
            fm.bottom = fm.descent
        }
        return widthPx
    }

    override fun draw(canvas: Canvas, text: CharSequence?, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
        if (collapsed) return
        // ★ 必须与 getSize 保持一致：图片上沿 = 基线 − 半高。
        //   所以这里用 y 算，**不要**用 top（top 是行顶，行顶随字号/行距在变）。
        val d = super.getDrawable()
        d.setBounds(0, 0, widthPx, targetHeight())
        canvas.save()
        canvas.translate(x, (y - (targetHeight() + 1) / 2).toFloat())
        d.draw(canvas)
        canvas.restore()
    }

    override fun getDrawable(): Drawable {
        val d = super.getDrawable()
        d.setBounds(0, 0, widthPx, targetHeight())
        return d
    }

    // FlowElementSpan：B 方案排版层消费
    override fun flowKind(): String = "image"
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

    override fun drawFlow(
        canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float, paint: Paint?
    ) {
        if (right <= left || bottom <= top) return
        val d = super.getDrawable()
        d.setBounds(left.toInt(), top.toInt(), right.toInt(), bottom.toInt())
        val save = canvas.save()
        MediaShape.clip(canvas, left, top, right, bottom, shapeName, cornerRadius)
        d.draw(canvas)
        canvas.restoreToCount(save)
    }
}
