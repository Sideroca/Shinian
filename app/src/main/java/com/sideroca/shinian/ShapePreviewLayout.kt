package com.sideroca.shinian

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.widget.FrameLayout

/** 视频取景预览框：按封面/卡片真实形状裁切预览画面，并画出形状边界。 */
class ShapePreviewLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    var shape: String = "roundrect"
    var radiusPx: Float = 0f
    private val density = resources.displayMetrics.density
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.BLACK
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = 0x88FFFFFF.toInt()
    }

    init {
        setWillNotDraw(false)
        clipChildren = true
        setBackgroundColor(Color.TRANSPARENT)
    }

    private fun clipPath(): Path = ShapePaths.path(
        shape, RectF(0f, 0f, width.toFloat(), height.toFloat()), radiusPx
    )

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width > 0 && height > 0) canvas.drawPath(clipPath(), fillPaint)
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (width <= 0 || height <= 0) {
            super.dispatchDraw(canvas)
            return
        }
        val p = clipPath()
        val save = canvas.save()
        canvas.clipPath(p)
        super.dispatchDraw(canvas)
        canvas.restoreToCount(save)
        canvas.drawPath(p, strokePaint)
    }
}
