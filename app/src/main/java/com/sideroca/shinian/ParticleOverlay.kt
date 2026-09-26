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

/** 编辑器特效层：删除文字 → 余烬 / 灰烬 / 上浮烟雾；输入 → 少量火星。
 *  纯装饰：不参与触摸（事件自动穿透到下层编辑器）。 */
class ParticleOverlay @JvmOverloads constructor(
    c: Context, attrs: AttributeSet? = null
) : View(c, attrs) {

    // kind: 0 = 余烬（亮、上飘）；1 = 烟雾（大、慢、渐淡）；2 = 灰烬（小、下落）
    private class P(
        var x: Float, var y: Float,
        var vx: Float, var vy: Float,
        var life: Float, val maxLife: Float,
        var size: Float, val kind: Int, val warm: Float
    )

    private val parts = ArrayList<P>(220)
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

    /** 删除文字：在 (x,y) 处整体喷发：余烬（亮）+ 烟雾（上浮）+ 灰烬（下落） */
    fun burn(x: Float, y: Float) {
        val nEmber = 4 + rnd.nextInt(3)
        for (i in 0 until nEmber) {
            val a = rnd.nextDouble() * Math.PI * 2
            parts.add(
                P(
                    x = x + (rnd.nextFloat() - 0.5f) * 10f,
                    y = y + (rnd.nextFloat() - 0.5f) * 8f,
                    vx = (cos(a) * 20.0).toFloat() + (rnd.nextFloat() - 0.5f) * 20f,
                    vy = -(46f + rnd.nextFloat() * 76f),
                    life = 0f,
                    maxLife = 0.38f + rnd.nextFloat() * 0.34f,
                    size = 1.3f + rnd.nextFloat() * 1.9f,
                    kind = 0,
                    warm = rnd.nextFloat()
                )
            )
        }
        val nSmoke = 2 + rnd.nextInt(2)
        for (i in 0 until nSmoke) {
            parts.add(
                P(
                    x = x + (rnd.nextFloat() - 0.5f) * 14f,
                    y = y - rnd.nextFloat() * 8f,
                    vx = (rnd.nextFloat() - 0.5f) * 12f,
                    vy = -(14f + rnd.nextFloat() * 16f),
                    life = 0f,
                    maxLife = 0.75f + rnd.nextFloat() * 0.45f,
                    size = 4.5f + rnd.nextFloat() * 4.5f,
                    kind = 1,
                    warm = rnd.nextFloat()
                )
            )
        }
        val nAsh = 3 + rnd.nextInt(2)
        for (i in 0 until nAsh) {
            parts.add(
                P(
                    x = x + (rnd.nextFloat() - 0.5f) * 12f,
                    y = y + (rnd.nextFloat() - 0.5f) * 6f,
                    vx = (rnd.nextFloat() - 0.5f) * 22f,
                    vy = 14f + rnd.nextFloat() * 34f,
                    life = 0f,
                    maxLife = 0.5f + rnd.nextFloat() * 0.4f,
                    size = 1.1f + rnd.nextFloat() * 1.3f,
                    kind = 2,
                    warm = rnd.nextFloat()
                )
            )
        }
        if (parts.size > 220) {
            while (parts.size > 220) parts.removeAt(0)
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
                    vx = (sin(a) * 16.0).toFloat(),
                    vy = -(22f + rnd.nextFloat() * 40f),
                    life = 0f,
                    maxLife = 0.22f + rnd.nextFloat() * 0.2f,
                    size = 1.0f + rnd.nextFloat() * 1.4f,
                    kind = 0,
                    warm = 0.35f + rnd.nextFloat() * 0.4f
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
            val t = p.life / p.maxLife
            when (p.kind) {
                0 -> {
                    // 余烬：上飘、减速、由亮金转暗红
                    p.vy += 60f * dt
                    p.x += p.vx * dt
                    p.y += p.vy * dt
                    p.vx *= (1f - 1.6f * dt)
                    val alpha = ((1f - t) * 235).toInt().coerceIn(0, 255)
                    val r = p.size * (1f - 0.55f * t)
                    val rr = (255 * (1f - 0.20f * t)).toInt().coerceIn(130, 255)
                    val gg = (205 - 130 * p.warm * t).toInt().coerceIn(58, 230)
                    val bb = (118 - 86 * t).toInt().coerceIn(12, 140)
                    paint.color = (alpha shl 24) or (rr shl 16) or (gg shl 8) or bb
                    canvas.drawCircle(p.x, p.y, r, paint)
                }
                1 -> {
                    // 烟雾：慢慢上浮、变大、渐淡
                    p.x += (p.vx + 6f) * dt
                    p.y += p.vy * dt
                    p.vy *= (1f - 0.5f * dt)
                    p.size += 7f * dt
                    val alpha = ((1f - t) * 64).toInt().coerceIn(0, 255)
                    paint.color = (alpha shl 24) or (0x8A8A86)
                    canvas.drawCircle(p.x, p.y, p.size, paint)
                }
                else -> {
                    // 灰烬：小、暗、下落带点漂移
                    p.vy += 26f * dt
                    p.x += (p.vx + sin(p.life * 11f + p.warm * 6f) * 10f) * dt
                    p.y += p.vy * dt
                    val alpha = ((1f - t) * 170).toInt().coerceIn(0, 255)
                    paint.color = (alpha shl 24) or (0x55504A)
                    canvas.drawCircle(p.x, p.y, p.size, paint)
                }
            }
        }
        if (parts.isNotEmpty()) {
            postInvalidateOnAnimation()
        } else {
            running = false
            lastT = 0L
        }
    }
}
