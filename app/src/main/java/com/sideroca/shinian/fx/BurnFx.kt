package com.sideroca.shinian.fx
import com.sideroca.shinian.*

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
        val kind: Int, delay: Float = 0f, val rectFx: Boolean = false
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
    private val clipPath = android.graphics.Path()
    private val linePath = android.graphics.Path()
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
        if (!try { Settings.burnEffectEnabled() } catch (_: Throwable) { true }) return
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
        if (!try { Settings.burnEffectEnabled() } catch (_: Throwable) { true }) return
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
        if (!try { Settings.burnEffectEnabled() } catch (_: Throwable) { true }) return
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
                x + (rnd() - 0.5f) * ts * 0.35f, y,
                (rnd() - 0.5f) * ts * 0.18f, -(ts * (0.42f + rnd() * 0.40f)),
                null, ts * (0.55f + rnd() * 0.40f), 0.60f + rnd() * 0.50f, KIND_FLAME, 0f, true
            )
        )
        if (rnd() < 0.45f) {
            add(
                P(
                    x + (rnd() - 0.5f) * ts * 0.55f, y - rnd() * ts * 0.2f,
                    (rnd() - 0.5f) * ts * 0.35f, -(ts * (0.50f + rnd() * 0.90f)),
                    null, ts * 0.10f + rnd() * ts * 0.08f, 0.38f + rnd() * 0.40f, KIND_SPARK, 0f, true
                )
            )
        }
        if (rnd() < 0.26f) {
            add(
                P(
                    x + (rnd() - 0.5f) * ts * 0.6f, y,
                    (rnd() - 0.5f) * ts * 0.20f, ts * (0.08f + rnd() * 0.14f),
                    null, ts * 0.06f + rnd() * ts * 0.04f, 0.60f + rnd() * 0.45f, KIND_ASH, 0f, true
                )
            )
        }
        if (rnd() < 0.12f) {
            add(
                P(
                    x + (rnd() - 0.5f) * ts * 0.4f, y - ts * 0.4f,
                    (rnd() - 0.5f) * ts * 0.12f, -(ts * (0.22f + rnd() * 0.22f)),
                    null, ts * (0.42f + rnd() * 0.25f), 0.90f + rnd() * 0.55f, KIND_SMOKE, 0f, true
                )
            )
        }
    }

    private fun burnProgress(rb: RectBurn, nowNs: Long): Float {
        val elapsedMs = (nowNs - rb.startNs) / 1_000_000f
        return (elapsedMs / rb.durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
    }

    private fun frontYAt(rb: RectBurn, x: Float, nowNs: Long): Float {
        val r = rb.rect
        val tSec = (nowNs - rb.startNs) / 1_000_000_000f
        val p = burnProgress(rb, nowNs)
        val base = r.bottom - r.height() * p
        val w = max(1f, r.width())
        val nx = ((x - r.left) / w).coerceIn(0f, 1f)
        val amp = (w * 0.014f).coerceIn(1.2f * d(), 7f * d()).coerceAtMost(r.height() * 0.055f)
        return base + amp * (sin(nx * 8.5f + tSec * 2.3f) * 0.65f + sin(nx * 17f - tSec * 3.2f) * 0.35f)
    }

    private fun spawnRectParticles(rb: RectBurn, nowNs: Long, dt: Float) {
        val r = rb.rect
        val density = d()
        val widthDp = r.width() / density
        val rate = (widthDp / 22f).coerceIn(4.5f, 22f) // 个/秒；按尺寸自适应
        rb.carry += dt * rate
        val area = max(1f, r.width() * r.height())
        val unit = (kotlin.math.sqrt(area) / 22f).coerceIn(3.2f * density, 10.5f * density)
        var guard = 0
        while (rb.carry >= 1f && guard++ < 6) {
            rb.carry -= 1f
            val x = r.left + rnd() * r.width()
            val y = frontYAt(rb, x, nowNs) - unit * (rnd() * 0.25f)
            spawnEdgeFlame(x, y.coerceIn(r.top, r.bottom), unit * (0.78f + rnd() * 0.34f))
        }
    }

    private fun drawBurnEdge(canvas: Canvas, rb: RectBurn, burnY: Float, nowNs: Long) {
        val r = rb.rect
        val density = d()
        val minDim = min(r.width(), r.height())
        val edgeH = (minDim * 0.065f).coerceIn(2.0f * density, 9.5f * density)
        val segs = 16
        val tSec = (nowNs - rb.startNs) / 1_000_000_000f

        fun buildFrontPath(shiftY: Float) {
            linePath.reset()
            for (i in 0..segs) {
                val x = r.left + r.width() * i / segs
                val y = frontYAt(rb, x, nowNs) + shiftY
                if (i == 0) linePath.moveTo(x, y) else linePath.lineTo(x, y)
            }
        }

        // ① 剩余画面按波浪形燃烧前沿裁切（比死板水平直线自然）
        val bmp = rb.bmp
        if (bmp != null && !bmp.isRecycled) {
            clipPath.reset()
            clipPath.moveTo(r.left, r.top)
            clipPath.lineTo(r.right, r.top)
            for (i in segs downTo 0) {
                val x = r.left + r.width() * i / segs
                clipPath.lineTo(x, frontYAt(rb, x, nowNs))
            }
            clipPath.close()
            canvas.save()
            canvas.clipPath(clipPath)
            bmpPaint.alpha = 255
            // 只取目标矩形这一块屏幕位图（1:1 原位），不要把整张截图缩放塞进媒体矩形。
            val full = android.graphics.Rect(0, 0, bmp.width, bmp.height)
            val want = android.graphics.Rect(
                r.left.toInt(), r.top.toInt(), r.right.toInt(), r.bottom.toInt()
            )
            val src = android.graphics.Rect()
            if (src.setIntersect(want, full)) {
                val dst = RectF(src.left.toFloat(), src.top.toFloat(), src.right.toFloat(), src.bottom.toFloat())
                canvas.drawBitmap(bmp, src, dst, bmpPaint)
            }
            canvas.restore()
        }

        // ② 燃烧前沿：由外到内多层柔光 + 暗色焦边，避免一条粗硬色块
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        buildFrontPath(-edgeH * 0.35f)
        paint.strokeWidth = edgeH * 1.05f
        paint.color = 0xFF241109.toInt()
        paint.alpha = 145
        canvas.drawPath(linePath, paint)

        // 外晕
        buildFrontPath(0f)
        paint.strokeWidth = edgeH * 5.6f
        paint.color = flameColor(0.62f)
        paint.alpha = 34
        canvas.drawPath(linePath, paint)
        // 中晕
        paint.strokeWidth = edgeH * 2.35f
        paint.color = flameColor(0.42f)
        paint.alpha = 88
        canvas.drawPath(linePath, paint)
        // 亮芯
        paint.strokeWidth = edgeH * 0.72f
        paint.color = flameColor(0.10f)
        paint.alpha = 232
        canvas.drawPath(linePath, paint)

        // ③ 自定义贴图：随机错落地贴在燃烧前沿上方，而不是机械平铺方块
        val bm = customBmp
        if (bm != null && !bm.isRecycled) {
            val count = ((r.width() / (edgeH * 5.5f)).toInt()).coerceIn(2, 10)
            bmpPaint.alpha = 190
            for (i in 0 until count) {
                val phase = (i * 0.6180339f + tSec * 0.23f) % 1f
                val x = r.left + phase * r.width()
                val y = frontYAt(rb, x, nowNs)
                val fw = edgeH * (3.2f + ((i * 7) % 5) * 0.45f)
                val fh = edgeH * (4.6f + ((i * 3) % 4) * 0.55f)
                oval.set(x - fw * 0.5f, y - fh * 0.78f, x + fw * 0.5f, y + fh * 0.18f)
                canvas.drawBitmap(bm, null, oval, bmpPaint)
            }
            bmpPaint.alpha = 255
        }
        paint.style = Paint.Style.FILL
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

        // 先画媒体/折叠的“从下往上烧掉”位图与燃烧前沿（独立于文字燃烧）
        if (rectBurns.isNotEmpty()) {
            val it = rectBurns.iterator()
            while (it.hasNext()) {
                val rb = it.next()
                val p = burnProgress(rb, now)
                val r = rb.rect
                val baseBurnY = r.bottom - r.height() * p
                if (p < 1f) {
                    drawBurnEdge(canvas, rb, baseBurnY, now)
                    spawnRectParticles(rb, now, dt)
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
                    if (q.rectFx) {
                        val innerR = r * (0.55f + 0.15f * (1f - k))
                        paint.color = flameColor((k * 0.72f).coerceIn(0f, 0.82f))
                        paint.alpha = (a * 0.45f).toInt().coerceIn(0, 255)
                        oval.set(q.x - r * 1.15f, q.y - r * 1.55f, q.x + r * 1.15f, q.y + r * 0.65f)
                        canvas.drawOval(oval, paint)
                        paint.color = flameColor((k * 0.36f).coerceIn(0f, 0.5f))
                        paint.alpha = a
                        oval.set(q.x - innerR * 0.85f, q.y - innerR * 1.25f, q.x + innerR * 0.85f, q.y + innerR * 0.55f)
                        canvas.drawOval(oval, paint)
                        continue
                    }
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
                    if (q.rectFx) {
                        val rr = q.size * (1f - 0.5f * k)
                        paint.color = flameColor(0.2f)
                        paint.alpha = (a * 0.32f).toInt().coerceIn(0, 255)
                        canvas.drawCircle(q.x, q.y, rr * 2.2f, paint)
                        paint.color = flameColor(0.04f)
                        paint.alpha = a
                        canvas.drawCircle(q.x, q.y, rr, paint)
                        continue
                    }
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
