package com.sideroca.shinian

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** 编辑器特效层：删除文字 → 燃烧的余烬粒子；输入 → 少量火星。
 *  纯装饰：不参与触摸（事件自动穿透到下层编辑器）。 */
class ParticleOverlay @JvmOverloads constructor(
    c: Context, attrs: AttributeSet? = null
) : View(c, attrs) {

    private class P(
        var x: Float, var y: Float,
        var vx: Float, var vy: Float,
        var life: Float, val maxLife: Float,
        val size: Float, val warm: Float
    )

    private val parts = ArrayList<P>(160)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var lastT = 0L
    private var running = false
    private val rnd = Random(System.currentTimeMillis())

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onTouchEvent(event: MotionEvent): Boolean = false

    /** 删除文字：在 (x,y) 处喷一团"烧掉"的余烬 */
    fun burn(x: Float, y: Float) {
        val n = 6 + rnd.nextInt(4)
        for (i in 0 until n) {
            val a = rnd.nextDouble() * Math.PI * 2
            parts.add(
                P(
                    x = x + (rnd.nextFloat() - 0.5f) * 10f,
                    y = y + (rnd.nextFloat() - 0.5f) * 8f,
                    vx = (cos(a) * 26.0).toFloat() + (rnd.nextFloat() - 0.5f) * 24f,
                    vy = -(42f + rnd.nextFloat() * 84f),
                    life = 0f,
                    maxLife = 0.34f + rnd.nextFloat() * 0.38f,
                    size = 1.6f + rnd.nextFloat() * 2.6f,
                    warm = rnd.nextFloat()
                )
            )
        }
        if (parts.size > 150) {
            while (parts.size > 150) parts.removeAt(0)
        }
        start()
    }

    /** 打字：光标处少量小火星 */
    fun spark(x: Float, y: Float) {
        val n = 2 + rnd.nextInt(2)
        for (i in 0 until n) {
            val a = rnd.nextDouble() * Math.PI * 2
            parts.add(
                P(
                    x = x + (rnd.nextFloat() - 0.5f) * 8f,
                    y = y + (rnd.nextFloat() - 0.5f) * 6f,
                    vx = (sin(a) * 18.0).toFloat(),
                    vy = -(20f + rnd.nextFloat() * 44f),
                    life = 0f,
                    maxLife = 0.22f + rnd.nextFloat() * 0.20f,
                    size = 1.1f + rnd.nextFloat() * 1.6f,
                    warm = 0.30f + rnd.nextFloat() * 0.45f
                )
            )
        }
        start()
    }

    private fun start() {
        if (running) return
        running = true
        lastT = 0L
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val now = System.nanoTime()
        if (lastT == 0L) lastT = now
        var dt = (now - lastT) / 1_000_000_000f
        lastT = now
        if (dt > 0.05f) dt = 0.05f
        if (dt <= 0f) dt = 0.016f

        val it = parts.iterator()
        while (it.hasNext()) {
            val p = it.next()
            p.life += dt
            if (p.life >= p.maxLife) {
                it.remove()
                continue
            }
            p.vy += 60f * dt          // 上升减速
            p.x += p.vx * dt
            p.y += p.vy * dt
            p.vx *= (1f - 1.6f * dt)
            val t = p.life / p.maxLife
            val alpha = ((1f - t) * 235).toInt().coerceIn(0, 255)
            val r = p.size * (1f - 0.55f * t)
            val rr = (255 * (1f - 0.22f * t)).toInt().coerceIn(120, 255)
            val gg = (192 - 128 * p.warm * t).toInt().coerceIn(52, 225)
            val bb = (96 - 76 * t).toInt().coerceIn(8, 130)
            paint.color = (alpha shl 24) or (rr shl 16) or (gg shl 8) or bb
            canvas.drawCircle(p.x, p.y, r, paint)
        }
        if (parts.isNotEmpty()) {
            postInvalidateOnAnimation()
        } else {
            running = false
            lastT = 0L
        }
    }
}
