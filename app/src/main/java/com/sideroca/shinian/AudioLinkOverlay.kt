package com.sideroca.shinian

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View

/**
 * 首页声音按钮「按住拖到卡片」的银白连线覆盖层。
 * 纯绘制、不接收触摸；由 MainActivity 在 Activity 级触摸分发里驱动。
 */
class AudioLinkOverlay(context: Context) : View(context) {

    private val density = resources.displayMetrics.density
    private var active = false
    private var ax = 0f
    private var ay = 0f
    private var fx = 0f
    private var fy = 0f
    private var targetRect: RectF? = null
    private var targetCenterX = 0f
    private var targetCenterY = 0f
    private var hasTarget = false

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 10f * density
        color = 0x55DDE6F2.toInt()
    }
    private val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 4.2f * density
        color = 0xCCE6EDF7.toInt()
    }
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 1.7f * density
        color = Color.WHITE
    }
    private val dotFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }
    private val dotHalo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x66DDE6F2.toInt()
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 2.5f * density
        color = 0xEEFFFFFF.toInt()
    }
    private val ringGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 9f * density
        color = 0x55CFE0F5.toInt()
    }

    init {
        setWillNotDraw(false)
        isClickable = false
        isFocusable = false
        visibility = GONE
    }

    fun begin(anchorX: Float, anchorY: Float) {
        ax = anchorX
        ay = anchorY
        fx = anchorX
        fy = anchorY
        active = true
        visibility = VISIBLE
        invalidate()
    }

    fun update(fingerX: Float, fingerY: Float, target: RectF?) {
        fx = fingerX
        fy = fingerY
        targetRect = target
        hasTarget = target != null
        if (target != null) {
            targetCenterX = target.centerX()
            targetCenterY = target.centerY()
        }
        invalidate()
    }

    fun finish() {
        active = false
        targetRect = null
        hasTarget = false
        visibility = GONE
    }

    override fun onDraw(canvas: Canvas) {
        if (!active) return
        // 终点：手指；如果悬停在卡片上，稍微吸向卡片中心一点，线条更像“牵住了这张封面”
        val ex = if (hasTarget) fx + (targetCenterX - fx) * 0.18f else fx
        val ey = if (hasTarget) fy + (targetCenterY - fy) * 0.18f else fy

        // 轻微弧度更像“牵线”，但本质仍是连接按钮与手指
        val path = Path()
        path.moveTo(ax, ay)
        val dx = ex - ax
        val dy = ey - ay
        val dist = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(1f)
        val bend = (dist * 0.08f).coerceAtMost(26f * density)
        val nx = -dy / dist
        val ny = dx / dist
        val cx = (ax + ex) / 2f + nx * bend
        val cy = (ay + ey) / 2f + ny * bend
        path.quadTo(cx, cy, ex, ey)

        canvas.drawPath(path, glowPaint)
        canvas.drawPath(path, outerPaint)
        canvas.drawPath(path, corePaint)

        // 起点光环（按钮端）
        canvas.drawCircle(ax, ay, 11f * density, dotHalo)
        canvas.drawCircle(ax, ay, 4.5f * density, dotFill)
        // 终点圆点（手指/目标端）
        canvas.drawCircle(ex, ey, 15f * density, dotHalo)
        canvas.drawCircle(ex, ey, 5.5f * density, dotFill)

        // 目标卡片银白描边
        val r = targetRect
        if (r != null) {
            val rr = 12f * density
            canvas.drawRoundRect(r, rr, rr, ringGlowPaint)
            canvas.drawRoundRect(r, rr, rr, ringPaint)
        }
    }
}
