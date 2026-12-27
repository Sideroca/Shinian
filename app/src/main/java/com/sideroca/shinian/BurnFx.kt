package com.sideroca.shinian

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.widget.TextView
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 删除火焰特效：
 *  · 文字删除：字身白热→变色→上飘 + 火焰舌/火星/烟/灰烬（原有闪译同款）；
 *  · 图片/视频/GIF/折叠/公式删除：先把原画面烘成位图，火焰从**下往上**逐层烧掉，
 *    默认 2 秒（可在自定义外观里调）；底部有炽热燃烧线 + 持续喷发的火焰粒子；
 *  · 支持经典/冷焰/赤焰/导入自定义贴图；自定义贴图用于火焰/火星粒子与燃烧线。
 */
class BurnFx(private val host: TextView) {

    private companion object {
        const val KIND_CHAR = 0
        const val KIND_FLAME = 1
        const val KIND_SPARK = 2
        const val KIND_SMOKE = 3
        const val KIND_ASH = 4
        const val KIND_SCORCH = 5
        const val MAX_PARTICLES = 460
        const val MAX_CHARS = 12
    }

    private class P(
        var x: Float, var y: Float, var vx: Float, var vy: Float,
        val text: String?, val size: Float, val life: Float,
        val kind: Int, delay: Float = 0f
    ) {
        var age: Float = -delay
    }

    private class RectBurn(
        var bmp: Bitmap?,
        val rect: RectF,
        val durationMs: Long,
        val startNs: Long
    ) {
        var carry: Float = 0f
    }

    private val list = ArrayList<P>(MAX_PARTICLES)
    private val rectBurns = ArrayList<RectBurn>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val oval = RectF()
    private var lastNs = 0L
    private var effectStyle = "classic"
    private var customBmp: Bitmap? = null

    private fun d(): Float = try { host.resources.displayMetrics.density } catch (_: Throwable) { 1f }

    private fun refreshEffect() {
        effectStyle = try { Settings.burnEffectStyle() } catch (_: Throwable) { "classic" }
        customBmp = if (effectStyle == "custom") {
            try { BurnEffect.loadBitmap(host.context) } catch (_: Throwable) { null }
        } else null
    }

    /** 删除文字时调用（旧编辑器 NoteEditText 路径）。 */
    fun fire(snippet: String, delStart: Int, n: Int) {
        if (snippet.isEmpty() || n <= 0) return
        refreshEffect()
        val layout = host.layout ?: return
        val textLen = layout.text.length
        val base = host.textSize
        if (base <= 0f) return
        val count = min(snippet.length, MAX_CHARS)
        for (i in 0 until count) {
            val off = (delStart + i).coerceIn(0, textLen)
            val line = layout.getLineForOffset(off)
            val cy = (layout.getLineTop(line) + layout.getLineBottom(line)) / 2f
            val cx = layout.getPrimaryHorizontal(off)
            spawnOne(snippet[i], cx, cy, sizeAt(off, base), i * 0.035f)
        }
    }

    data class GlyphPos(val x: Float, val y: Float, val size: Float)

    /** FlowLayout 文字删除：按字符位置列表点火。 */
    fun fireAt(snippet: String, items: List<GlyphPos>) {
        if (snippet.isEmpty() || items.isEmpty()) return
        refreshEffect()
        val count = minOf(snippet.length, items.size, MAX_CHARS)
        for (i in 0 until count) {
            val it = items[i]
            spawnOne(snippet[i], it.x, it.y, it.size.coerceIn(4f, 400f), i * 0.035f)
        }
    }

    /**
     * 媒体/折叠/公式删除：给一块画面位图，从下往上烧掉。
     * 坐标是宿主 View 的本地坐标（已含 padding）。
     */
    fun fireRect(bitmap: Bitmap?, left: Float, top: Float, right: Float, bottom: Float, durationMs: Long = -1L) {
        if (right <= left || bottom <= top) return
        refreshEffect()
        val dur = if (durationMs > 0) durationMs else try { Settings.burnEffectDurationMs().toLong() } catch (_: Throwable) { 2000L }
        rectBurns.add(RectBurn(bitmap, RectF(left, top, right, bottom), dur.coerceIn(600L, 5000L), System.nanoTime()))
    }

    private fun sizeAt(off: Int, base: Float): Float {
        val t = host.text as? Spanned ?: return base
        if (off < 0 || off >= t.length) return base
        val spans = t.getSpans(off, off + 1, RelativeSizeSpan::class.java)
        if (spans.isEmpty()) return base
        var k = 1f
        for (s in spans) k *= s.sizeChange
        return (base * k).coerceIn(4f, 400f)
    }

    private fun add(p: P) {
        if (list.size < MAX_PARTICLES) list.add(p)
    }

    private fun rnd(): Float = Math.random().toFloat()

    private fun spawnOne(ch: Char, x: Float, y: Float, ts: Float, delay: Float) {
        add(P(x, y + ts * 0.30f, 0f, 0f, null, ts * 0.34f, 0.30f, KIND_SCORCH, delay))
        val cc = if (ch == '\uFFFC') ' ' else ch
        if (cc != ' ') {
            add(
                P(
                    x, y - ts * 0.25f, (rnd() - 0.5f) * ts * 0.08f, -(ts * (0.55f + rnd() * 0.35f)),
                    cc.toString(), ts * 1.045f, 0.55f + rnd() * 0.25f, KIND_CHAR, delay
                )
            )
        }
        repeat(2) { i ->
            add(
                P(
                    x + (i - 0.5f) * ts * 0.5f + (rnd() - 0.5f) * ts * 0.2f, y - ts * 0.1f,
                    (rnd() - 0.5f) * ts * 0.12f, -(ts * (0.7f + rnd() * 0.6f)),
                    null, ts * (0.34f + rnd() * 0.22f), 0.32f + rnd() * 0.22f, KIND_FLAME, delay + i * 0.02f
                )
            )
        }
        repeat(2) {
            add(
                P(
                    x + (rnd() - 0.5f) * ts * 0.8f, y - rnd() * ts * 0.6f,
                    (rnd() - 0.5f) * ts * 0.25f, -(ts * (0.5f + rnd() * 0.8f)),
                    null, ts * 0.08f + rnd() * ts * 0.06f, 0.30f + rnd() * 0.35f, KIND_SPARK, delay
                )
            )
        }
        add(
            P(
                x + (rnd() - 0.5f) * ts * 0.5f, y - ts * 0.5f,
                (rnd() - 0.5f) * ts * 0.10f, -(ts * (0.25f + rnd() * 0.20f)),
                null, ts * (0.30f + rnd() * 0.18f), 0.70f + rnd() * 0.40f, KIND_SMOKE, delay + 0.05f
            )
        )
        add(
            P(
                x + (rnd() - 0.5f) * ts * 0.7f, y, (rnd() - 0.5f) * ts * 0.20f,
                ts * (0.10f + rnd() * 0.18f), null, ts * 0.05f + rnd() * ts * 0.03f,
                0.60f + rnd() * 0.40f, KIND_ASH, delay + 0.10f
            )
        )
    }

    private fun spawnEdgeFlame(x: Float, y: Float, ts: Float) {
        add(
            P(
                x + (rnd() - 0.5f) * ts * 0.4f, y,
                (rnd() - 0.5f) * ts * 0.16f, -(ts * (0.55f + rnd() * 0.55f)),
                null, ts * (0.34f + rnd() * 0.28f), 0.60f + rnd() * 0.45f, KIND_FLAME
            )
        )
        if (rnd() < 0.6f) {
            add(
                P(
                    x + (rnd() - 0.5f) * ts * 0.7f, y - rnd() * ts * 0.25f,
                    (rnd() - 0.5f) * ts * 0.30f, -(ts * (0.55f + rnd() * 0.8f)),
                    null, ts * 0.08f + rnd() * ts * 0.06f, 0.35f + rnd() * 0.35f, KIND_SPARK
                )
            )
        }
        if (rnd() < 0.35f) {
            add(
                P(
                    x + (rnd() - 0.5f) * ts * 0.8f, y,
                    (rnd() - 0.5f) * ts * 0.18f, ts * (0.08f + rnd() * 0.16f),
                    null, ts * 0.05f + rnd() * ts * 0.03f, 0.55f + rnd() * 0.35f, KIND_ASH
                )
            )
        }
        if (rnd() < 0.16f) {
            add(
                P(
                    x + (rnd() - 0.5f) * ts * 0.4f, y - ts * 0.3f,
                    (rnd() - 0.5f) * ts * 0.10f, -(ts * (0.30f + rnd() * 0.25f)),
                    null, ts * (0.34f + rnd() * 0.20f), 0.85f + rnd() * 0.45f, KIND_SMOKE
                )
            )
        }
    }

    private fun spawnRectParticles(rb: RectBurn, burnY: Float, dt: Float) {
        val r = rb.rect
        val density = d()
        val widthDp = r.width() / density
        val rate = (widthDp / 15f).coerceIn(8f, 40f) // 个/秒
        rb.carry += dt * rate
        val ts = (20f * density).coerceIn(9f * density, max(9f * density, r.height() * 0.22f))
        var guard = 0
        while (rb.carry >= 1f && guard++ < 8) {
            rb.carry -= 1f
            val x = r.left + rnd() * r.width()
            val y = burnY + (rnd() - 0.2f) * ts * 0.25f
            spawnEdgeFlame(x, y.coerceIn(r.top, r.bottom), ts * (0.85f + rnd() * 0.35f))
        }
    }

    private fun drawBurnEdge(canvas: Canvas, rb: RectBurn, burnY: Float) {
        val r = rb.rect
        val density = d()
        val edgeH = max(8f * density, min(26f * density, r.height() * 0.12f))
        paint.style = Paint.Style.FILL
        paint.color = flameColor(0.48f)
        paint.alpha = 225
        canvas.drawRoundRect(
            RectF(r.left - 2f * density, burnY - edgeH * 0.55f, r.right + 2f * density, burnY + edgeH * 0.12f),
            edgeH * 0.3f, edgeH * 0.3f, paint
        )
        paint.color = flameColor(0.04f)
        paint.alpha = 240
        canvas.drawRoundRect(
            RectF(r.left, burnY - edgeH * 0.26f, r.right, burnY + edgeH * 0.06f),
            edgeH * 0.16f, edgeH * 0.16f, paint
        )
        val bm = customBmp
        if (bm != null && !bm.isRecycled) {
            val tileW = edgeH * 2.6f
            val tileH = edgeH * 2.2f
            var x = r.left
            var n = 0
            bmpPaint.alpha = 215
            while (x < r.right && n < 32) {
                oval.set(x - tileW * 0.15f, burnY - tileH * 0.72f, x + tileW, burnY + tileH * 0.35f)
                canvas.drawBitmap(bm, null, oval, bmpPaint)
                x += tileW
                n++
            }
        }
    }

    /** 推进并绘制；返回 true = 还有画面/粒子活着（宿主需继续 invalidate）。 */
    fun draw(canvas: Canvas): Boolean {
        if (list.isEmpty() && rectBurns.isEmpty()) {
            lastNs = 0L
            return false
        }
        val now = System.nanoTime()
        val dt = if (lastNs == 0L) 0.016f
        else ((now - lastNs) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.06f)
        lastNs = now
        paint.typeface = host.typeface

        // 先画媒体/折叠的“从下往上烧掉”位图与燃烧线
        if (rectBurns.isNotEmpty()) {
            val it = rectBurns.iterator()
            while (it.hasNext()) {
                val rb = it.next()
                val elapsedMs = (now - rb.startNs) / 1_000_000f
                val p = (elapsedMs / rb.durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
                val r = rb.rect
                val burnY = r.bottom - r.height() * p
                val bmp = rb.bmp
                if (bmp != null && !bmp.isRecycled && burnY > r.top + 0.5f) {
                    canvas.save()
                    canvas.clipRect(r.left, r.top, r.right, burnY)
                    bmpPaint.alpha = 255
                    canvas.drawBitmap(bmp, null, r, bmpPaint)
                    canvas.restore()
                }
                if (p < 1f) {
                    drawBurnEdge(canvas, rb, burnY)
                    spawnRectParticles(rb, burnY, dt)
                } else {
                    try { if (rb.bmp != null && !rb.bmp!!.isRecycled) rb.bmp!!.recycle() } catch (_: Throwable) {}
                    it.remove()
                }
            }
        }

        val iter = list.iterator()
        while (iter.hasNext()) {
            val q = iter.next()
            q.age += dt
            if (q.age < 0f) continue
            if (q.age >= q.life) {
                iter.remove()
                continue
            }
            val k = q.age / q.life
            when (q.kind) {
                KIND_CHAR -> {
                    q.x += q.vx * dt
                    q.y += q.vy * dt
                    q.vy -= 26f * dt
                    q.x += sin(q.age * 14f + q.y * 0.05f) * 18f * dt
                    paint.textSize = q.size * (1f - 0.25f * k)
                    paint.color = flameColor(k)
                    paint.alpha = ((1f - k * k) * 255f).toInt().coerceIn(0, 255)
                    q.text?.let { s -> canvas.drawText(s, q.x, q.y, paint) }
                }
                KIND_FLAME -> {
                    q.x += q.vx * dt
                    q.y += q.vy * dt
                    q.x += sin(q.age * 18f + q.x * 0.07f) * 26f * dt
                    val r = q.size * (1f - 0.55f * k)
                    val a = ((1f - k * k) * 235f).toInt().coerceIn(0, 255)
                    val bm = customBmp
                    if (bm != null && !bm.isRecycled) {
                        bmpPaint.alpha = a
                        oval.set(q.x - r * 1.65f, q.y - r * 2.0f, q.x + r * 1.65f, q.y + r * 0.95f)
                        canvas.drawBitmap(bm, null, oval, bmpPaint)
                    } else {
                        oval.set(q.x - r * 0.62f, q.y - r, q.x + r * 0.62f, q.y + r)
                        paint.color = flameColor(k)
                        paint.alpha = a
                        canvas.drawOval(oval, paint)
                    }
                }
                KIND_SPARK -> {
                    q.x += q.vx * dt
                    q.y += q.vy * dt
                    q.vy -= 40f * dt
                    val a = ((1f - k) * 255f).toInt().coerceIn(0, 255)
                    val bm = customBmp
                    if (bm != null && !bm.isRecycled) {
                        val rr = q.size * (2.2f - 0.8f * k)
                        bmpPaint.alpha = a
                        oval.set(q.x - rr, q.y - rr, q.x + rr, q.y + rr)
                        canvas.drawBitmap(bm, null, oval, bmpPaint)
                    } else {
                        paint.color = flameColor(k)
                        paint.alpha = a
                        canvas.drawCircle(q.x, q.y, q.size * (1f - 0.6f * k), paint)
                    }
                }
                KIND_SMOKE -> {
                    q.x += q.vx * dt
                    q.y += q.vy * dt
                    q.x += sin(q.age * 5f + q.x * 0.03f) * 12f * dt
                    paint.color = if (effectStyle == "cold") 0xFF384A52.toInt() else 0xFF3A3A3A.toInt()
                    paint.alpha = (sin(k * Math.PI.toFloat()) * 90f).toInt().coerceIn(0, 90)
                    canvas.drawCircle(q.x, q.y, q.size * (0.7f + k * 0.9f), paint)
                }
                KIND_ASH -> {
                    q.x += q.vx * dt
                    q.y += q.vy * dt
                    val flick = if (sin(q.age * 30f + q.x) > 0f) 1f else 0.45f
                    paint.color = if (effectStyle == "cold") 0xFF6C8A96.toInt() else 0xFFB0603A.toInt()
                    paint.alpha = ((1f - k) * 200f * flick).toInt().coerceIn(0, 200)
                    canvas.drawCircle(q.x, q.y, q.size, paint)
                }
                KIND_SCORCH -> {
                    val r = q.size * (1f - 0.4f * k)
                    oval.set(q.x - r * 0.9f, q.y - r * 0.35f, q.x + r * 0.9f, q.y + r * 0.35f)
                    paint.color = 0xFF241109.toInt()
                    paint.alpha = ((1f - k) * 120f).toInt().coerceIn(0, 120)
                    canvas.drawOval(oval, paint)
                }
            }
        }
        return list.isNotEmpty() || rectBurns.isNotEmpty()
    }

    /** 颜色随特效风格变化：经典/冷焰/赤焰；自定义贴图时文字仍用经典色。 */
    private fun flameColor(k: Float): Int = when (effectStyle) {
        "cold" -> when {
            k < 0.14f -> lerp(0xFFF2FFFF.toInt(), 0xFF9FF7FF.toInt(), k / 0.14f)
            k < 0.38f -> lerp(0xFF9FF7FF.toInt(), 0xFF3FC7FF.toInt(), (k - 0.14f) / 0.24f)
            k < 0.64f -> lerp(0xFF3FC7FF.toInt(), 0xFF1677D2.toInt(), (k - 0.38f) / 0.26f)
            k < 0.84f -> lerp(0xFF1677D2.toInt(), 0xFF0B3C8C.toInt(), (k - 0.64f) / 0.20f)
            else -> lerp(0xFF0B3C8C.toInt(), 0xFF061A45.toInt(), (k - 0.84f) / 0.16f)
        }
        "crimson" -> when {
            k < 0.12f -> lerp(0xFFFFF3E0.toInt(), 0xFFFFC37A.toInt(), k / 0.12f)
            k < 0.36f -> lerp(0xFFFFC37A.toInt(), 0xFFFF5722.toInt(), (k - 0.12f) / 0.24f)
            k < 0.62f -> lerp(0xFFFF5722.toInt(), 0xFFD81B60.toInt(), (k - 0.36f) / 0.26f)
            k < 0.84f -> lerp(0xFFD81B60.toInt(), 0xFF8E0E2A.toInt(), (k - 0.62f) / 0.22f)
            else -> lerp(0xFF8E0E2A.toInt(), 0xFF3E0510.toInt(), (k - 0.84f) / 0.16f)
        }
        else -> when {
            k < 0.12f -> lerp(0xFFFFFDE7.toInt(), 0xFFFFF176.toInt(), k / 0.12f)
            k < 0.35f -> lerp(0xFFFFF176.toInt(), 0xFFFFB300.toInt(), (k - 0.12f) / 0.23f)
            k < 0.60f -> lerp(0xFFFFB300.toInt(), 0xFFFF6D00.toInt(), (k - 0.35f) / 0.25f)
            k < 0.82f -> lerp(0xFFFF6D00.toInt(), 0xFFD84315.toInt(), (k - 0.60f) / 0.22f)
            else -> lerp(0xFFD84315.toInt(), 0xFF8E1B0A.toInt(), (k - 0.82f) / 0.18f)
        }
    }

    private fun lerp(c0: Int, c1: Int, t: Float): Int {
        val r = (Color.red(c0) + (Color.red(c1) - Color.red(c0)) * t).toInt()
        val g = (Color.green(c0) + (Color.green(c1) - Color.green(c0)) * t).toInt()
        val b = (Color.blue(c0) + (Color.blue(c1) - Color.blue(c0)) * t).toInt()
        return Color.argb(255, r, g, b)
    }
}
