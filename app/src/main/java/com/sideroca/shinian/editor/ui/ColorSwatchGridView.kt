package com.sideroca.shinian.editor.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import kotlin.math.min

/**
 * 单 View Canvas 色块网格：替代“每个色块一个 TextView + GradientDrawable”的做法。
 * 几百个颜色也只是画 几百个圆，不创建子 View，字色卡片不再卡顿。
 */
internal class ColorSwatchGridView(context: Context) : View(context) {
    var colors: List<Int> = emptyList()
        private set
    var columns: Int = 8
    var cellPx: Float = 30f * resources.displayMetrics.density
    var gapPx: Float = 6f * resources.displayMetrics.density
    var onPick: ((Int) -> Unit)? = null
    var selectedColor: Int? = null
        set(value) { field = value; invalidate() }

    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = 0x55000000
    }
    private val selectedStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        color = 0xFF1F2329.toInt()
    }
    private val selectedOuter = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = 0xFFFFFFFF.toInt()
    }
    private var cols = 8
    private var rows = 0

    fun setColors(list: List<Int>) {
        colors = list
        invalidate()
        requestLayout()
    }

    fun setSelection(color: Int?) {
        selectedColor = color
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        cols = columns.coerceAtLeast(1)
        rows = if (colors.isEmpty()) 1 else (colors.size + cols - 1) / cols
        val w = resolveSize((cols * cellPx + (cols - 1) * gapPx).toInt() + paddingLeft + paddingRight, widthMeasureSpec)
        val h = (rows * cellPx + (rows - 1) * gapPx).toInt() + paddingTop + paddingBottom
        setMeasuredDimension(w, resolveSize(h, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (colors.isEmpty()) return
        val r = cellPx * 0.46f
        for (i in colors.indices) {
            val row = i / cols
            val col = i % cols
            val cx = paddingLeft + col * (cellPx + gapPx) + cellPx / 2f
            val cy = paddingTop + row * (cellPx + gapPx) + cellPx / 2f
            val c = colors[i]
            fill.color = c
            canvas.drawCircle(cx, cy, r, fill)
            canvas.drawCircle(cx, cy, r, stroke)
            val sc = selectedColor
            if (sc != null && (c and 0x00FFFFFF) == (sc and 0x00FFFFFF)) {
                canvas.drawCircle(cx, cy, r + 2f * density, selectedOuter)
                canvas.drawCircle(cx, cy, r + 3f * density, selectedStroke)
            }
        }
    }

    private var downX = 0f
    private var downY = 0f
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x; downY = event.y
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (kotlin.math.abs(event.x - downX) > 24f * density || kotlin.math.abs(event.y - downY) > 24f * density) return true
                val col = ((event.x - paddingLeft) / (cellPx + gapPx)).toInt()
                val row = ((event.y - paddingTop) / (cellPx + gapPx)).toInt()
                if (col in 0 until cols && row >= 0) {
                    val idx = row * cols + col
                    if (idx in colors.indices) onPick?.invoke(colors[idx])
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
