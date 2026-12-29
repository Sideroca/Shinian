package com.sideroca.shinian.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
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
 * 编辑卡片里的控件预览：按真实控件尺寸等比缩放画出外观 + 真实命中框（虚线）。
 * 命中框可以直接拖动，拖动位移会按缩放比例换算回模型像素，保证精确。
 */
class UiControlPreviewView(context: Context) : View(context) {
    private var label: String = ""
    private var visual: UiVisualSpec? = null
    private var hit: UiHitRegion? = null
    private var removed = false
    private var baseW = 0
    private var baseH = 0
    private var drag = false
    private var dragDx = 0f
    private var dragDy = 0f
    private var downX = 0f
    private var downY = 0f
    var onHitMoved: ((Float, Float, Float, Float) -> Unit)? = null

    private val bgPaint = Paint().apply { color = 0xFFF2F2F2.toInt() }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF333333.toInt()
        textSize = 13f
    }
    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * resources.displayMetrics.density
        color = 0xFFBBBBBB.toInt()
    }
    private val hitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * resources.displayMetrics.density
        color = 0xFFD53A3A.toInt()
        pathEffect = DashPathEffect(floatArrayOf(8f, 5f), 0f)
    }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    fun setData(label: String, visual: UiVisualSpec?, hit: UiHitRegion?, removed: Boolean, width: Int = 0, height: Int = 0) {
        this.label = label
        this.visual = visual
        this.hit = hit
        this.removed = removed
        this.baseW = width
        this.baseH = height
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = (118f * resources.displayMetrics.density).toInt()
        setMeasuredDimension(w, h)
    }

    private fun scaleValue(): Float {
        val bw = if (baseW > 0) baseW else width.coerceAtLeast(1)
        val bh = if (baseH > 0) baseH else height.coerceAtLeast(1)
        if (baseW <= 0 || baseH <= 0) return 1f
        return minOf(width.toFloat() / bw, height.toFloat() / bh).coerceAtLeast(0.01f)
    }

    private fun stageRect(): RectF {
        val bw = if (baseW > 0) baseW else width
        val bh = if (baseH > 0) baseH else height
        val s = if (baseW > 0 && baseH > 0) scaleValue() else 1f
        val dw = bw * s
        val dh = bh * s
        val left = (width - dw) / 2f
        val top = (height - dh) / 2f
        return RectF(left, top, left + dw, top + dh)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
        val stage = stageRect()
        canvas.drawRect(stage, basePaint)
        if (removed) {
            textPaint.color = 0xFF999999.toInt()
            canvas.drawText("已拆掉（编辑模式幽灵）", stage.left + 8f, stage.centerY() + 5f, textPaint)
            textPaint.color = 0xFF333333.toInt()
            return
        }
        val v = visual
        var drewBitmap = false
        if (v != null && v.normalImage.isNotBlank()) {
            try {
                val bmp = BitmapFactory.decodeFile(v.normalImage)
                if (bmp != null) {
                    val pad = 4f * resources.displayMetrics.density
                    val aw = (stage.width() - pad * 2).coerceAtLeast(1f)
                    val ah = (stage.height() - pad * 2).coerceAtLeast(1f)
                    val k = when (v.fit) {
                        UiImageFit.STRETCH, UiImageFit.NINE_PATCH -> 0f
                        else -> minOf(aw / bmp.width, ah / bmp.height)
                    }
                    if (k == 0f) {
                        canvas.drawBitmap(bmp, null, RectF(stage.left + pad, stage.top + pad, stage.right - pad, stage.bottom - pad), bitmapPaint)
                    } else {
                        val dw = bmp.width * k
                        val dh = bmp.height * k
                        val l = stage.left + (stage.width() - dw) / 2f
                        val t = stage.top + (stage.height() - dh) / 2f
                        canvas.drawBitmap(bmp, null, RectF(l, t, l + dw, t + dh), bitmapPaint)
                    }
                    drewBitmap = true
                }
            } catch (_: Throwable) {
            }
        }
        if (!drewBitmap) {
            textPaint.color = 0xFF333333.toInt()
            canvas.drawText("${label}（暂无图/默认外观）", stage.left + 8f, stage.centerY() + 5f, textPaint)
        }
        val h = hit
        if (h != null && h.enabled && h.kind != UiHitKind.NONE) {
            val s = if (baseW > 0 && baseH > 0) scaleValue() else 1f
            val x0 = if (h.width > 0f) h.x else 0f
            val y0 = if (h.height > 0f) h.y else 0f
            val ww = if (h.width > 0f) h.width else if (baseW > 0) baseW.toFloat() else width.toFloat()
            val hh = if (h.height > 0f) h.height else if (baseH > 0) baseH.toFloat() else height.toFloat()
            val rect = RectF(
                stage.left + (x0 + dragDx) * s,
                stage.top + (y0 + dragDy) * s,
                stage.left + (x0 + dragDx + ww) * s,
                stage.top + (y0 + dragDy + hh) * s
            )
            if (h.kind == UiHitKind.OVAL) canvas.drawOval(rect, hitPaint)
            else if (h.kind == UiHitKind.POLYGON && h.points.size >= 3) {
                val p = Path()
                h.points.forEachIndexed { i, pt ->
                    val px = rect.left + pt.x * rect.width()
                    val py = rect.top + pt.y * rect.height()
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
        val s = if (baseW > 0 && baseH > 0) scaleValue() else 1f
        val x0 = if (h.width > 0f) h.x else 0f
        val y0 = if (h.height > 0f) h.y else 0f
        val ww = if (h.width > 0f) h.width else if (baseW > 0) baseW.toFloat() else width.toFloat()
        val hh = if (h.height > 0f) h.height else if (baseH > 0) baseH.toFloat() else height.toFloat()
        val stage = stageRect()
        val rect = RectF(stage.left + x0 * s, stage.top + y0 * s, stage.left + (x0 + ww) * s, stage.top + (y0 + hh) * s)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!rect.contains(event.x, event.y)) return false
                drag = true
                downX = event.x
                downY = event.y
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!drag) return false
                dragDx = event.x - downX
                dragDy = event.y - downY
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!drag) return false
                drag = false
                val dx = dragDx / s
                val dy = dragDy / s
                dragDx = 0f
                dragDy = 0f
                invalidate()
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    onHitMoved?.invoke(x0 + dx, y0 + dy, ww, hh)
                }
                return true
            }
        }
        return false
    }
}
