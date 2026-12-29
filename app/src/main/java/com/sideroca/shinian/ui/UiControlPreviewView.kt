package com.sideroca.shinian.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import com.sideroca.shinian.core.ui.UiHitKind
import com.sideroca.shinian.core.ui.UiHitRegion
import com.sideroca.shinian.core.ui.UiImageFit
import com.sideroca.shinian.core.ui.UiVisualSpec

/**
 * 编辑卡片里的控件预览：画出当前外观 + 真实命中框（虚线），命中框可以直接拖动。
 * 让“外观小、命中大”这种不等对映射在没有进入真实页面前也能直观看见。
 */
class UiControlPreviewView(context: Context) : View(context) {
    private var label: String = ""
    private var visual: UiVisualSpec? = null
    private var hit: UiHitRegion? = null
    private var removed = false
    private var dragging = false
    private var dragDx = 0f
    private var dragDy = 0f
    private var downX = 0f
    private var downY = 0f
    var onHitMoved: ((Float, Float) -> Unit)? = null

    private val bgPaint = Paint().apply { color = 0xFFF2F2F2.toInt() }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF333333.toInt()
        textSize = 14f
    }
    private val hitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * resources.displayMetrics.density
        color = 0xFFD53A3A.toInt()
        pathEffect = DashPathEffect(floatArrayOf(8f, 5f), 0f)
    }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    fun setData(label: String, visual: UiVisualSpec?, hit: UiHitRegion?, removed: Boolean) {
        this.label = label
        this.visual = visual
        this.hit = hit
        this.removed = removed
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = (96f * resources.displayMetrics.density).toInt()
        setMeasuredDimension(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
        if (removed) {
            textPaint.color = 0xFFAAAAAA.toInt()
            canvas.drawText("已拆掉（编辑模式幽灵）", 12f, height / 2f + 5f, textPaint)
            textPaint.color = 0xFF333333.toInt()
            return
        }
        val v = visual
        var drewBitmap = false
        if (v != null && v.normalImage.isNotBlank()) {
            try {
                val bmp = BitmapFactory.decodeFile(v.normalImage)
                if (bmp != null) {
                    val pad = 8f * resources.displayMetrics.density
                    val aw = width - pad * 2
                    val ah = height - pad * 2
                    val k = when (v.fit) {
                        UiImageFit.STRETCH, UiImageFit.NINE_PATCH -> 0f
                        else -> minOf(aw / bmp.width, ah / bmp.height)
                    }
                    if (k == 0f) {
                        canvas.drawBitmap(bmp, null, RectF(pad, pad, width - pad, height - pad), bitmapPaint)
                    } else {
                        val dw = bmp.width * k
                        val dh = bmp.height * k
                        val l = pad + (aw - dw) / 2f
                        val t = pad + (ah - dh) / 2f
                        canvas.drawBitmap(bmp, null, RectF(l, t, l + dw, t + dh), bitmapPaint)
                    }
                    drewBitmap = true
                }
            } catch (_: Throwable) {
            }
        }
        if (!drewBitmap) {
            canvas.drawText("${label}（暂无图片/默认外观）", 12f, height / 2f + 5f, textPaint)
        }
        val h = hit
        if (h != null && h.enabled && h.kind != UiHitKind.NONE) {
            val x = if (h.width > 0f) h.x else 0f
            val y = if (h.height > 0f) h.y else 0f
            val w = if (h.width > 0f) h.width else width.toFloat()
            val hh = if (h.height > 0f) h.height else height.toFloat()
            val rect = RectF(x + dragDx, y + dragDy, x + dragDx + w, y + dragDy + hh)
            if (h.kind == UiHitKind.OVAL) canvas.drawOval(rect, hitPaint)
            else if (h.kind == UiHitKind.POLYGON && h.points.size >= 3) {
                val p = Path()
                val cx = rect.left
                val cy = rect.top
                h.points.forEachIndexed { i, pt ->
                    val px = cx + pt.x * w
                    val py = cy + pt.y * hh
                    if (i == 0) p.moveTo(px, py) else p.lineTo(px, py)
                }
                p.close()
                canvas.drawPath(p, hitPaint)
            } else canvas.drawRect(rect, hitPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val h = hit ?: return false
        if (removed || !h.enabled || h.kind == UiHitKind.NONE) return false
        val x = if (h.width > 0f) h.x else 0f
        val y = if (h.height > 0f) h.y else 0f
        val w = if (h.width > 0f) h.width else width.toFloat()
        val hh = if (h.height > 0f) h.height else height.toFloat()
        val rect = RectF(x + dragDx, y + dragDy, x + dragDx + w, y + dragDy + hh)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!rect.contains(event.x, event.y)) return false
                dragging = true
                downX = event.x
                downY = event.y
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) return false
                dragDx = event.x - downX
                dragDy = event.y - downY
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!dragging) return false
                dragging = false
                val nx = x + dragDx
                val ny = y + dragDy
                dragDx = 0f
                dragDy = 0f
                invalidate()
                if (event.actionMasked == MotionEvent.ACTION_UP) onHitMoved?.invoke(nx, ny)
                return true
            }
        }
        return false
    }
}
