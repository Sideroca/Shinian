package com.sideroca.shinian

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.text.Layout
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 黑洞吞噬特效。
 *
 * ## 和「燃烧」的根本区别
 * 燃烧是**粒子做物理积分**（每帧 v += a*dt）。黑洞**不做积分** ——
 * 每个字只带一个进度 `t`，位置由**闭式参数曲线**直接算出来。
 *
 * 好处：每帧**零对象分配**（对象池）、可复现、参数一调就变，而且**算得极少**。
 *
 * ## 分层（用户的原话："黑洞是黑洞，字是字"）
 *  · 只画：先画字 → 再画洞。**洞的黑色视界天然遮挡飞进去的字**，
 *    所以"进入视界就消失"是**免费的**，不需要任何判断。
 *
 * ## 兼容性（刻意做到极致）
 * 只用 `Canvas + Paint + Matrix + 多层半透明圆`：
 *  · **不用** `RuntimeShader`（Android 13+）
 *  · **不用** `RenderEffect`（Android 12+）
 *  · **不用** `BlurMaskFilter`（硬件加速下会被忽略）
 *  → 从 Android 7 到最新，**表现完全一致**。
 *
 * ## 性能
 * 每个字**预渲染成一张小位图**（一次），之后每帧只做 `drawBitmap` + 矩阵。
 * 所以上限可以开到 [MAX_GLYPHS]（600），是燃烧（160）的 3.75 倍，而且还有余量。
 * （真正贵的从来不是"数量"，是 `drawText` 的中文字形整形。）
 */
class HoleFx(private val density: Float) {

    // ───────────────────────── 洞的状态 ─────────────────────────

    var cx = 0f
        private set
    var cy = 0f
        private set

    /** 视界半径（px） */
    var radius = 0f
        private set

    /** 5 个语义槽的颜色（由调用方从 Palette/Settings 灌进来） */
    var cVoid = 0xFF0A0A0C.toInt()
    var cRing = 0xFFFFF6E4.toInt()
    var cIn = 0xFFCFE0FF.toInt()
    var cOut = 0xFFFF8A3C.toInt()
    var cGlow = 0xFFFFB070.toInt()

    /** 吸积盘相对视界的外缘倍数 */
    var diskOuter = 3.1f

    /** 盘面倾角：0 = 正视，1 = 侧视（0.55 左右最像 Interstellar 那张） */
    var inclination = 0.55f

    /** 一次吞噬总共转几圈（用户要「转好几圈」） */
    var turns = 6f

    /** 整体时长倍数：1 = 默认（约 2.6 秒） */
    var speed = 1f

    // ───────────────────────── 被吞的字 ─────────────────────────

    private class G {
        var ch: Char = ' '
        var ox = 0f              // 原位置（相对本 View）
        var oy = 0f
        var r0 = 0f              // 起始半径（原位置到洞的距离）
        var a0 = 0f              // 起始角
        var turns = 6f
        var t = 0f               // 已用时间（秒）
        var dur = 1f             // 总时长（秒）
        var size = 40f
        var tf: android.graphics.Typeface? = null
        var used = false
    }

    private val pool = ArrayList<G>(MAX_GLYPHS)
    private val glyphs = ArrayList<G>(MAX_GLYPHS)

    /** 错峰：字按顺序起飞，像瀑布一样 */
    private var stagger = 0f

    private val matrix = Matrix()
    private val drawPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val solid = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val oval = RectF()
    private val bmpCache = HashMap<String, Bitmap>()

    /**
     * 红移用的颜色滤镜：**按 8 档预建好，绝不在每帧 new**。
     * （每帧 new 一个 ColorMatrixColorFilter = 每帧给 GC 上供，那是我最不想要的东西。）
     */
    private val warmCache = Array(9) { i -> warmMatrix(i / 8f) }

    /** 洞与字都还在动吗（宿主据此决定要不要续帧） */
    fun isActive(): Boolean = glyphs.isNotEmpty()

    fun clear() {
        for (g in glyphs) g.used = false
        glyphs.clear()
    }

    /** 洞挪位置（首页拖拽时用） */
    fun moveTo(x: Float, y: Float) {
        cx = x
        cy = y
    }

    fun setRadius(r: Float) {
        radius = r
    }

    // ───────────────────────── 开吞 ─────────────────────────

    /**
     * 把 [from, to) 这段文字交给黑洞。
     *
     * ⚠️ **必须在正文删除之前调用** —— 因为位置要从 [layout] 上现场采样
     * （和燃烧同一个套路：删掉之后 Layout 就没有那段字了）。
     *
     * @param src    被吞的内容（**自带副本**）
     * @param layout 用来取每个字原始位置的 Layout
     * @param offX/offY 内容相对本 View 的偏移（= `totalPaddingLeft/Top`）。
     *   ⚠️ **Layout 坐标 ≠ Canvas 坐标** —— 中间差着 padding。现在 etContent 没 padding
     *   （所以燃烧那边碰巧是对的），但谁以后加一个，不带偏移的写法就会整体歪掉。
     */
    fun suck(
        src: CharSequence, layout: Layout, from: Int, to: Int,
        fontPx: Float, tf: android.graphics.Typeface?,
        offX: Float = 0f, offY: Float = 0f
    ) {
        val n = to - from
        if (n <= 0) return
        stagger = (0.62f / n).coerceAtMost(0.045f)          // 总错峰约 0.6 秒
        var i = 0
        while (i < n && glyphs.size < MAX_GLYPHS) {
            val off = from + i
            if (off >= layout.text.length) break
            val line = layout.getLineForOffset(off)
            val y = (layout.getLineTop(line) + layout.getLineBottom(line)) / 2f + offY
            val x = layout.getPrimaryHorizontal(off) + fontPx * 0.5f + offX
            val g = obtain()
            g.ch = src[i]
            g.ox = x
            g.oy = y
            g.size = fontPx
            g.tf = tf
            val dx = x - cx
            val dy = y - cy
            g.r0 = sqrt(dx * dx + dy * dy).coerceAtLeast(radius * 1.15f)
            g.a0 = kotlin.math.atan2(dy, dx)
            g.turns = turns * (0.85f + ((i * 37) % 100) / 100f * 0.3f)
            g.dur = (2.6f / speed) * (0.9f + ((i * 53) % 100) / 100f * 0.25f)
            g.t = -i * stagger                                  // 负数 = 还没起飞
            g.used = true
            glyphs.add(g)
            i++
        }
    }

    private fun obtain(): G {
        for (g in pool) if (!g.used) return g
        val g = G()
        pool.add(g)
        return g
    }

    // ───────────────────────── 每帧 ─────────────────────────

    /** 推进并绘制。返回 true = 还有东西在动，宿主请续帧。 */
    fun draw(canvas: Canvas): Boolean {
        if (glyphs.isEmpty()) return false
        val dt = FRAME

        // ① 先画字（洞后画 → 视界天然遮挡）
        val it = glyphs.iterator()
        while (it.hasNext()) {
            val g = it.next()
            g.t += dt
            if (g.t >= g.dur) {
                g.used = false
                it.remove()
                continue
            }
            if (g.t < 0f) continue                                // 还没起飞
            drawGlyph(canvas, g)
        }

        // ② 再画洞
        drawHole(canvas)

        return glyphs.isNotEmpty()
    }

    private fun drawGlyph(canvas: Canvas, g: G) {
        val p = (g.t / g.dur).coerceIn(0f, 1f)
        // 半径：从原位置一路收到视界
        val r = g.r0 * (1f - p).pow(0.88f) + radius * 0.15f
        // 角度：smoothstep → 中段转得最快，首尾慢（内快外慢 + 末尾时间膨胀）
        val ang = g.a0 + g.turns * TWO_PI * smooth(p)
        val x = cx + r * cos(ang)
        val y = cy + r * sin(ang)

        // ★「先慢后快变小」：由半径的幂次推出来，和螺旋天然协调
        val base = (r / g.r0).coerceIn(0.02f, 1f)
        val scale = base.pow(0.6f)
        // 朝向：潮汐对齐 —— 字头指向洞，绕行时跟着转
        val rot = Math.toDegrees((ang + Math.PI).toDouble()).toFloat()

        val bmp = glyphBitmap(g.ch, g.size, g.tf) ?: return
        // 红移：越靠内越偏暖、越暗
        val warm = (1f - base).coerceIn(0f, 1f)
        drawPaint.colorFilter = warmFilter(warm)
        drawPaint.alpha = ((1f - smoothOut(p)) * 255f).toInt().coerceIn(0, 255)

        matrix.reset()
        matrix.postTranslate(-bmp.width / 2f, -bmp.height / 2f)
        matrix.postRotate(rot)
        matrix.postScale(scale, scale)
        matrix.postTranslate(x, y)
        canvas.drawBitmap(bmp, matrix, drawPaint)

        // 爱因斯坦环形的一个"廉价副像"：环外低透明的镜像副本
        if (p > 0.25f && p < 0.9f) {
            val r2 = g.r0 * (1f - p).pow(0.6f) * 1.55f + radius * 0.2f
            val x2 = cx + r2 * cos(ang + 0.06f)
            val y2 = cy + r2 * sin(ang + 0.06f)
            drawPaint.alpha = (drawPaint.alpha * 0.22f).toInt()
            matrix.reset()
            matrix.postTranslate(-bmp.width / 2f, -bmp.height / 2f)
            matrix.postScale(-scale * 0.92f, scale * 0.92f)     // 镜像
            matrix.postTranslate(x2, y2)
            canvas.drawBitmap(bmp, matrix, drawPaint)
        }
    }

    // ───────────────────────── 洞本体 ─────────────────────────

    private fun drawHole(canvas: Canvas) {
        val r = radius

        // ① 外围辉光：**多层半透明圆**（硬件加速友好；BlurMaskFilter 在硬件加速下会被忽略）
        solid.style = Paint.Style.FILL
        var i = 4
        while (i >= 1) {
            val f = i / 4f
            solid.color = cGlow
            solid.alpha = (16 * (1f - f * 0.55f)).toInt().coerceIn(0, 255)
            canvas.drawCircle(cx, cy, r * (1.35f + f * 1.5f), solid)
            i--
        }

        // ② 吸积盘：两条椭圆弧
        val dy = r * inclination
        val rout = r * diskOuter
        val rin = r * 1.55f

        ring.strokeWidth = (r * 0.42f).coerceAtLeast(2f)
        ring.color = cOut
        ring.alpha = 235
        oval.set(cx - rout, cy - dy, cx + rout, cy + dy)
        canvas.drawOval(oval, ring)                                  // 主盘

        ring.strokeWidth = (r * 0.20f).coerceAtLeast(1.5f)
        ring.color = cIn
        ring.alpha = 245
        oval.set(cx - rin, cy - rin * inclination * 0.75f, cx + rin, cy + rin * inclination * 0.75f)
        canvas.drawOval(oval, ring)                                  // 内盘

        // ★「翘起来的那半个」—— Interstellar 那个画面的标志
        ring.strokeWidth = (r * 0.16f).coerceAtLeast(1.5f)
        ring.color = cRing
        ring.alpha = 150
        oval.set(cx - rin * 0.96f, cy - rin * (1f + inclination) * 0.95f, cx + rin * 0.96f, cy - rin * 0.15f)
        canvas.drawOval(oval, ring)

        // ③ 光子环：细亮
        ring.strokeWidth = (r * 0.055f).coerceAtLeast(1f)
        ring.color = cRing
        ring.alpha = 255
        canvas.drawCircle(cx, cy, r * 1.03f, ring)
        // 一侧更亮（多普勒：转向你的那一侧被增亮）
        ring.strokeWidth = (r * 0.075f).coerceAtLeast(1f)
        ring.alpha = 190
        oval.set(cx - r * 1.03f, cy - r * 1.03f, cx + r * 1.03f, cy + r * 1.03f)
        canvas.drawArc(oval, -58f, 116f, false, ring)

        // ④ 视界：**最后画** → 天然遮挡一切飞进去的东西
        solid.color = cVoid
        solid.alpha = 255
        canvas.drawCircle(cx, cy, r, solid)
    }

    // ───────────────────────── 字的位图缓存 ─────────────────────────

    /**
     * 把字预渲染成一张**白色**小图（一次）。之后每帧只 drawBitmap + 染色。
     * 这是"能把上限从 160 抬到 600"的真正原因。
     */
    private fun glyphBitmap(ch: Char, fontPx: Float, tf: android.graphics.Typeface?): Bitmap? {
        val key = ch.code.toString() + "@" + fontPx.toInt() + "@" + (tf?.hashCode() ?: 0)
        bmpCache[key]?.let { return it }
        if (bmpCache.size > 512) bmpCache.clear()
        return try {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = fontPx
                typeface = tf
                color = Color.WHITE
                isSubpixelText = true
            }
            val s = ch.toString()
            val w = Math.ceil(p.measureText(s).toDouble()).toInt().coerceIn(1, 512)
            val fm = p.fontMetrics
            val h = Math.ceil((fm.descent - fm.ascent).toDouble()).toInt().coerceIn(1, 512)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            Canvas(bmp).drawText(s, 0f, -fm.ascent, p)
            bmpCache[key] = bmp
            bmp
        } catch (t: Throwable) {
            Logs.e("HoleFx", t, "字形位图生成失败")
            null
        }
    }

    /** 红移：越靠内越暖、越暗（8 档预建，取用时零分配） */
    private fun warmFilter(k: Float): ColorMatrixColorFilter =
        warmCache[(k.coerceIn(0f, 1f) * 8f).toInt().coerceIn(0, 8)]

    private fun warmMatrix(k: Float): ColorMatrixColorFilter {
        val m = ColorMatrix()
        val warm = 1f + 0.45f * k
        val dim = 1f - 0.35f * k
        m.set(
            floatArrayOf(
                warm * dim, 0f, 0f, 0f, 0f,
                0f, 0.92f * dim, 0f, 0f, 0f,
                0f, 0f, 0.72f * dim, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        return ColorMatrixColorFilter(m)
    }

    private companion object {
        const val MAX_GLYPHS = 600
        const val FRAME = 0.016f
        const val TWO_PI = 6.2831855f
    }

    /** 0→1 的平滑过渡（中段最快 → 天然得到"中段转得最猛"） */
    private fun smooth(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    /** 尾巴的淡出（只在最后 15% 才淡） */
    private fun smoothOut(p: Float): Float {
        if (p < 0.85f) return 0f
        val x = (p - 0.85f) / 0.15f
        return x * x * (3f - 2f * x)
    }
}
