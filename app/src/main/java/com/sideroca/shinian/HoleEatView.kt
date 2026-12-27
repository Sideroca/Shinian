package com.sideroca.shinian

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 黑洞吞噬覆盖层：把选区的混合内容位图切成碎片，
 * 每片按距黑洞的延迟旋转、缩小、螺旋吸入，最后落到视界深处消失。
 * 不改内容层；删除由调用方先做，undo 可救。
 */
class HoleEatView(context: Context) : View(context) {

    var onFinished: (() -> Unit)? = null

    private val density = resources.displayMetrics.density
    private var bitmap: Bitmap? = null
    private var srcRect = RectF()
    private var holeX = 0f
    private var holeY = 0f
    private var holeR = 24f
    private var animator: ValueAnimator? = null
    private var progress = 0f
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val hole = HoleFx(density).apply {
        val style = Settings.bhStyle()
        this.style = style
        setSkin(loadHoleSkin(context, style), 3.4f)
        diskOuter = 2.4f
        drift = false
        dormant = 0f
        alwaysVisible = true
        ringSpin = style == "cosmic"
    }

    private class Particle(
        var sx: Float, var sy: Float,
        val dx: Float, val dy: Float,
        val src: Rect,
        val delay: Float,
        val spin: Float,
        val baseAngle: Float,
        val dist: Float
    )

    private val particles = ArrayList<Particle>()
    private var cols = 5
    private var rows = 6

    init {
        setWillNotDraw(false)
        isClickable = true
    }

    fun start(bmp: Bitmap, rect: RectF, centerX: Float, centerY: Float, radius: Float) {
        bitmap = bmp
        srcRect = RectF(rect)
        holeX = centerX
        holeY = centerY
        holeR = radius
        hole.cVoid = Settings.bhColor(Palette.Slot.VOID)
        hole.cRing = Settings.bhColor(Palette.Slot.RING)
        hole.cIn = Settings.bhColor(Palette.Slot.DISK_IN)
        hole.cOut = Settings.bhColor(Palette.Slot.DISK_OUT)
        hole.cGlow = Settings.bhColor(Palette.Slot.GLOW)
        hole.setRadius(radius)
        hole.radiusMax = max(radius, radius * 1.35f)
        hole.moveTo(centerX, centerY)
        buildParticles()
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1450L
            interpolator = LinearInterpolator()
            addUpdateListener { a ->
                progress = a.animatedValue as Float
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    finish()
                }
            })
        }
        animator?.start()
    }

    private fun buildParticles() {
        particles.clear()
        val b = bitmap ?: return
        val cols = if (b.width >= b.height) 7 else 5
        val rows = if (b.width >= b.height) 5 else 7
        this.cols = cols; this.rows = rows
        val cw = b.width.toFloat() / cols
        val ch = b.height.toFloat() / rows
        val w = srcRect.width()
        val h = srcRect.height()
        for (r in 0 until rows) for (c in 0 until cols) {
            val src = Rect(
                (c * cw).toInt().coerceIn(0, b.width - 1),
                (r * ch).toInt().coerceIn(0, b.height - 1),
                ((c + 1) * cw).toInt().coerceIn(1, b.width),
                ((r + 1) * ch).toInt().coerceIn(1, b.height)
            )
            if (src.right <= src.left || src.bottom <= src.top) continue
            val cx = srcRect.left + (c + 0.5f) * w / cols
            val cy = srcRect.top + (r + 0.5f) * h / rows
            val dx = cx - holeX
            val dy = cy - holeY
            val d = hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(1f)
            val delay = ((c + r).toFloat() / (cols + rows - 2).coerceAtLeast(1)) * 0.18f
            particles.add(
                Particle(
                    sx = cx, sy = cy,
                    dx = cw, dy = ch,
                    src = src,
                    delay = delay,
                    spin = if ((r + c) % 2 == 0) 520f else -460f,
                    baseAngle = atan2(dy, dx),
                    dist = d
                )
            )
        }
    }

    private fun finish() {
        try { bitmap?.recycle() } catch (_: Throwable) {}
        bitmap = null
        particles.clear()
        onFinished?.invoke()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val b = bitmap ?: return
        val p0 = progress
        val cx = holeX
        val cy = holeY
        for (part in particles) {
            val t = ((p0 - part.delay) / (1f - part.delay).coerceAtLeast(0.01f)).coerceIn(0f, 1f)
            if (t >= 0.995f) continue
            // 半径从初始距离缩到 0；角度随进度旋转
            val remain = (1f - t) * (1f - t)
            val rad = part.dist * remain
            val ang = part.baseAngle + t * 3.4f * Math.PI.toFloat()
            val x = cx + cos(ang) * rad
            val y = cy + sin(ang) * rad
            val scale = (1f - t * 0.86f).coerceAtLeast(0.08f)
            val alpha = (255f * (1f - t * 0.7f)).toInt().coerceIn(0, 255)
            paint.alpha = alpha
            canvas.save()
            canvas.translate(x, y)
            canvas.rotate(part.spin * t)
            canvas.scale(scale, scale)
            val dst = RectF(-part.dx / 2f, -part.dy / 2f, part.dx / 2f, part.dy / 2f)
            canvas.drawBitmap(b, part.src, dst, paint)
            canvas.restore()
        }
        // 画黑洞本体（粒子穿过中心时被视界自然遮住）
        if (hole.draw(canvas)) postInvalidateOnAnimation()
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        try { bitmap?.recycle() } catch (_: Throwable) {}
        bitmap = null
        super.onDetachedFromWindow()
    }
}
