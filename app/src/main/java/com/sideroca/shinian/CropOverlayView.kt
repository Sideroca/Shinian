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
        if (circle) {
            // 先铺一层压暗，再把圆内“擦亮”：框外仍然暗，框内是最终效果
            val layer = canvas.saveLayer(0f, 0f, w, h, null)
            canvas.drawColor(dim.color)
            val clear = Paint(Paint.ANTI_ALIAS_FLAG)
            clear.xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
            val r = minOf(f.width(), f.height()) / 2f
            canvas.drawCircle(f.centerX(), f.centerY(), r, clear)
            canvas.restoreToCount(layer)
            canvas.drawCircle(f.centerX(), f.centerY(), r, border)
        } else {
            canvas.drawRect(0f, 0f, w, f.top, dim)
            canvas.drawRect(0f, f.bottom, w, h, dim)
            canvas.drawRect(0f, f.top, f.left, f.bottom, dim)
            canvas.drawRect(f.right, f.top, w, f.bottom, dim)
            canvas.drawRect(f, border)
        }
    }
}
