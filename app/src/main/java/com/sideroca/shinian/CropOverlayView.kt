package com.sideroca.shinian

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.util.AttributeSet
import android.view.View

class CropOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var frame: RectF? = null
    var circle = false
    /** 取景框形状：默认 rect；首页卡片取景传 roundrect/circle/...（与卡片本体同一套 ShapePaths） */
    var shape: String = "rect"
    var radiusDp: Float = 12f

    private val dim = Paint().apply { color = 0x99000000.toInt() }
    private val border = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * resources.displayMetrics.density
        color = 0xE6FFFFFF.toInt()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val f = frame ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        val useShape = circle || (shape.isNotBlank() && shape != "rect")
        if (useShape) {
            val effShape = if (circle && shape == "rect") "circle" else shape
            val radiusPx = if (effShape == "roundrect") {
                val scale = f.width() / (HomeCardSpec.WIDTH_DP * resources.displayMetrics.density).coerceAtLeast(1f)
                radiusDp * resources.displayMetrics.density * scale
            } else 0f
            val path = ShapePaths.path(effShape, f, radiusPx)
            val layer = canvas.saveLayer(0f, 0f, w, h, null)
            canvas.drawColor(dim.color)
            val clear = Paint(Paint.ANTI_ALIAS_FLAG)
            clear.xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
            canvas.drawPath(path, clear)
            canvas.restoreToCount(layer)
            canvas.drawPath(path, border)
        } else {
            canvas.drawRect(0f, 0f, w, f.top, dim)
            canvas.drawRect(0f, f.bottom, w, h, dim)
            canvas.drawRect(0f, f.top, f.left, f.bottom, dim)
            canvas.drawRect(f.right, f.top, w, f.bottom, dim)
            canvas.drawRect(f, border)
        }
    }
}
