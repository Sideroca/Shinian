package com.sideroca.shinian

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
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

    /** 视界半径（px）—— **会随"吃得多少"长大** */
    var radius = 0f
        private set

    /** 初始半径（调用方设定）。[radius] 在它与 [radiusMax] 之间插值 */
    private var radiusMin = 40f

    /** 「吃得越多越大」的上限（px） */
    var radiusMax = 210f

    /** 累计吞掉多少个字 —— 生长曲线的输入（会话内累计） */
    private var eatenTotal = 0

    /** 漂移。**只在有东西吃的时候动** —— 书写时保持安静，不打扰 */
    var drift = true
    private var driftT = 0f
    private var driftX = 0f
    private var driftY = 0f

    /**
     * **常驻显示**（首页那颗"固定黑洞"用它）。
     * 编辑器里是 false：只有在吞噬动画期间才画洞。
     */
    var alwaysVisible = false

    /** 盘面图案相位（0..1）—— "盘在流"的观感来自它 */
    private var spin = 0f

    /** 上一帧有没有画过洞（用来"再刷一帧擦掉鬼影"） */
    private var lastPainted = false

    /** 5 个语义槽的颜色（由调用方从 Palette/Settings 灌进来） */
    var cVoid = 0xFF0A0A0C.toInt()
    var cRing = 0xFFFFF6E4.toInt()
    var cIn = 0xFFCFE0FF.toInt()
    var cOut = 0xFFFF8A3C.toInt()
    var cGlow = 0xFFFFB070.toInt()

    /** 吸积盘相对视界的外缘倍数 */
    var diskOuter = 3.1f

    /** 「被指到」时鼓一下（首页拖东西靠近洞口时用） */
    var flare = 1f

    /**
     * **休眠程度**：`0` = 完全苏醒（正在吃），`1` = 完全休眠。
     *
     * 真实黑洞就是这样：**没有东西吃的时候，吸积盘会冷掉、暗掉**，
     * 只剩一个黑点加一圈极淡的环（人马座 A* 平时就这模样）。
     * 首页那颗平时就处在休眠态 —— 它既给位置提示、又不吵。
     */
    var dormant = 0f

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

    /** 吸积盘：用**径向渐变**填一个压扁的圆盘（比纯色描边亮得多，也真得多） */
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

    /** 洞挪位置（拖拽/摆放用）。**挪完记得调 [clampInto]**，否则会贴边被切掉。 */
    fun moveTo(x: Float, y: Float) {
        cx = x
        cy = y
    }

    /**
     * 把洞夹进视野里 —— **保证整颗（含吸积盘）都看得见**。
     *
     * 用户实测："黑洞不是完整的" —— 因为盘有半径的 [diskOuter] 倍，
     * 贴在边上时右边／下边就被视图切掉了。所以摆好位置后一定要过一遍这个。
     */
    fun clampInto(w: Int, h: Int, padPx: Float = 0f) {
        if (w <= 0 || h <= 0) return
        val need = radius * flare * diskOuter + padPx
        cx = cx.coerceIn(need, (w - need).coerceAtLeast(need))
        cy = cy.coerceIn(need, (h - need).coerceAtLeast(need))
    }

    fun setRadius(r: Float) {
        radiusMin = r
        radius = grownRadius()
    }

    /**
     * 生长曲线：**指数饱和** —— 一开始长得快，后来慢慢停。
     * （和原视频那种"工作时间越久它越大"是同一个手感；也避免它无限膨胀把屏幕吃光。）
     */
    private fun grownRadius(): Float {
        val k = (1.0 - kotlin.math.exp(-eatenTotal / 320.0)).toFloat()
        return radiusMin + (radiusMax - radiusMin) * k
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
        val wasActive = glyphs.isNotEmpty()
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
        // ★ 吃得越多越大
        eatenTotal += i
        radius = grownRadius()
        // 新的一口：漂移从 0 起（否则第一个字会"跳"到漂移之后的位置）
        if (!wasActive) {
            driftT = 0f
            driftX = 0f
            driftY = 0f
        }
    }

    private fun obtain(): G {
        for (g in pool) if (!g.used) return g
        val g = G()
        pool.add(g)
        return g
    }

    // ───────────────────────── 每帧 ─────────────────────────

    /** 推进并绘制。返回 true = **还有东西在动**（宿主请再刷一帧）。 */
    fun draw(canvas: Canvas): Boolean {
        val hasGlyphs = glyphs.isNotEmpty()
        val paintHole = hasGlyphs || alwaysVisible

        if (!paintHole) {
            // ★ 上一帧画过洞、这一帧不该画了 → **再刷一帧把那个洞擦掉**。
            //   EditText 没有背景、框架不会自动清屏；少了这一步会在正文上留下一个黑洞"鬼影"。
            if (lastPainted) {
                lastPainted = false
                return true
            }
            return false
        }
        lastPainted = true

        val dt = FRAME
        spin = (spin + dt * 0.22f) % 1f
        // 漂移：**尺寸越大，飘得越快越远**（原视频里那颗就是"越大越躁"）
        if (hasGlyphs || drift) {
            val k = (radius / radiusMin).coerceIn(1f, 6f)
            driftT += dt * (0.7f + (k - 1f) * 0.55f)
            val amp = radius * 0.30f
            driftX = sin(driftT * 1.7f) * amp
            driftY = cos(driftT * 1.1f) * amp * 0.6f
        }

        // ① 先画字（洞后画 → 视界天然遮挡）
        if (hasGlyphs) {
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
        val x = cx + driftX + r * cos(ang)
        val y = cy + driftY + r * sin(ang)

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
        // ★ 潮汐拉伸：越靠近洞，越沿**径向**被拉长。
        //   旋转之后字的"上"方向正对着洞 → 所以**拉长局部 y 轴 = 沿径向拉长**。
        //   这就是"被掰弯 / 被拉长"的廉价等效（真·引力透镜要接管文字渲染，那是后面的事）。
        val stretch = 1f + 0.85f * (1f - base)
        matrix.postScale(scale, scale * stretch)
        matrix.postTranslate(x, y)
        canvas.drawBitmap(bmp, matrix, drawPaint)

        // 爱因斯坦环形的一个"廉价副像"：环外低透明的镜像副本
        if (p > 0.25f && p < 0.9f) {
            val r2 = g.r0 * (1f - p).pow(0.6f) * 1.55f + radius * 0.2f
            val x2 = cx + driftX + r2 * cos(ang + 0.06f)
            val y2 = cy + driftY + r2 * sin(ang + 0.06f)
            drawPaint.alpha = (drawPaint.alpha * 0.22f).toInt()
            matrix.reset()
            matrix.postTranslate(-bmp.width / 2f, -bmp.height / 2f)
            matrix.postScale(-scale * 0.92f, scale * 0.92f)     // 镜像
            matrix.postTranslate(x2, y2)
            canvas.drawBitmap(bmp, matrix, drawPaint)
        }
    }

    /**
     * 洞本体。**「亮堂」的秘密在这里**：
     *  · 纯黑的视界（真的黑）+ 很亮的环 → **高对比 = 亮**
     *  · 辉光用多层半透明圆叠出来（不用模糊）
     *  · 吸积盘用径向渐变填，中间那一圈最亮
     */

    // ───────────────────── A 皮肤：结构求真 + 材质求纸 ─────────────────────
    //
    // 用户拍板：「哪一种更真实就用哪一个」→ 选 A：**光子环紧贴视界**才是真的
    // （那是光绕黑洞好几圈才逃出来的一圈），发亮的盘在更外面。
    //
    // ★ 两个场都用 **RadialGradient 编码 α 斜坡** —— 这就是"连续场"在 Canvas 上的写法，
    //   不叠层、不谈 per-layer α（那条路上我今天摔过两次）。
    //
    // ★ 坐标系**就地解决**（这一招消掉了今天反复咬我们的"圆/椭圆"）：
    //   · **暗带**在 `canvas.scale(1, incl)` 里画 → 局部半径 ρ **就是**椭圆半径 re ✓
    //   · **长尾**不缩放          → 局部半径 ρ **就是**屏幕半径 rs ✓
    //   → "盘用椭圆、晕用圆"这条规则，在代码里就是"一处在 scale 里、一处不在"。
    private val bandPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tailPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var gradR = -1f

    /** 倾角：短轴/长轴。子窗从**渲染**里量出 0.551 / 0.545 → 取 0.55 */
    private val incl = 0.55f

    private fun ensureGrads(r: Float) {
        if (Math.abs(gradR - r) < 0.5f && bandPaint.shader != null) return
        gradR = r
        // ① 暗带（椭圆空间）：1.19R~1.72R；峰值"与纸差 ≈96" → α ≈ 96/177 ≈ 0.54
        bandPaint.shader = try {
            RadialGradient(
                0f, 0f, r * 2.6f,
                intArrayOf(
                    0, withA(cOut, 0f),
                    withA(cOut, 0.18f), withA(cOut, 0.54f),
                    withA(cOut, 0.42f), withA(cOut, 0.12f), 0
                ),
                floatArrayOf(0f, 1.19f / 2.6f, 1.45f / 2.6f, 1.72f / 2.6f, 2.10f / 2.6f, 1f),
                Shader.TileMode.CLAMP
            )
        } catch (t: Throwable) {
            Logs.e("HoleFx", t, "暗带渐变失败"); null
        }
        // ② 长尾（屏幕空间）：幂律 136/rs^2.14；**盘内硬置零**（否则灰会从洞里漏出来）
        tailPaint.shader = try {
            val n = 12
            val cols = IntArray(n + 1)
            val pos = FloatArray(n + 1)
            for (i in 0..n) {
                val rr = 1.0f + 5.0f * i / n
                pos[i] = rr / 6.0f
                val diff = if (rr < 1.25f) 0f else 136f / Math.pow(rr.toDouble(), 2.14).toFloat()
                cols[i] = withA(cGlow, (diff / 206f).coerceIn(0f, 1f))
            }
            RadialGradient(0f, 0f, r * 6f, cols, pos, Shader.TileMode.CLAMP)
        } catch (t: Throwable) {
            Logs.e("HoleFx", t, "长尾渐变失败"); null
        }
    }

    /**
     * 洞本体（A 皮肤）。
     * 顺序：长尾 → 暗带 → 印痕 → **亮线** → **视界**（最后画，压掉一切）。
     */
    private fun drawHole(canvas: Canvas) {
        val d = dormant.coerceIn(0f, 1f)
        val r = radius * flare * (1f - 0.42f * d)        // 休眠：缩小 42%
        if (r < 1f) return
        ensureGrads(r)
        val hx = cx + driftX
        val hy = cy + driftY
        val dim = 1f - 0.62f * d                          // 休眠：整体变淡（但不清零）
        val dimA = (255 * dim).toInt().coerceIn(0, 255)

        canvas.save()
        canvas.translate(hx, hy)

        // ① 长尾（屏幕空间 = 圆）：几乎看不见的淡影，铺到 6R
        tailPaint.alpha = dimA
        canvas.drawCircle(0f, 0f, r * 6f, tailPaint)

        canvas.save()
        canvas.scale(1f, incl)                            // ★ 此后局部半径 = 椭圆半径 re

        // ② 暗带（椭圆）：纸被压过的痕
        bandPaint.alpha = dimA
        canvas.drawCircle(0f, 0f, r * 2.6f, bandPaint)

        // ③ 印痕：3 圈同心，很淡
        ring.style = Paint.Style.STROKE
        ring.color = cIn
        ring.alpha = (26 * dim).toInt().coerceIn(0, 255)
        ring.strokeWidth = (r * 0.10f).coerceAtLeast(density)
        for (q in floatArrayOf(1.30f, 1.50f, 1.70f)) canvas.drawCircle(0f, 0f, r * q, ring)

        // ④ ★ 亮线：**紧贴视界** —— 这是 A 的骨（真实黑洞的光子环就在这儿）
        ring.color = cRing
        ring.alpha = dimA
        ring.strokeWidth = (r * 0.055f).coerceAtLeast(density * 1.1f)
        canvas.drawCircle(0f, 0f, r * 1.09f, ring)

        // ⑤ 视界：**纯黑**，最后画 → 压掉一切
        solid.style = Paint.Style.FILL
        solid.color = cVoid
        solid.alpha = 255
        canvas.drawCircle(0f, 0f, r, solid)

        canvas.restore()
        canvas.restore()
    }

    private fun withA(color: Int, a: Float): Int =
        (color and 0x00FFFFFF) or ((a.coerceIn(0f, 1f) * 255f).toInt() shl 24)

    private fun withA(color: Int, a: Int): Int = (color and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)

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
