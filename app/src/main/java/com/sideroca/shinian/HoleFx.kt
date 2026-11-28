package com.sideroca.shinian

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.text.Layout
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 载入黑洞皮肤位图。
 *
 * 这里是**原图裁切/等比缩放**，不重画、不描边：
 *  · cosmic = 第 2 张（星环/星尘），默认；
 *  · lotus  = 第 1 张（莲华），可选、不旋转。
 * 两张都保留原始构图，保留 2048 原图像素（屏幕实际约 600px，约 3 倍超采样），
 * 只在最外圈做透明羽化，避免方形奶油底露在纸上。不重画、不描边。
 */
fun loadHoleSkin(ctx: android.content.Context, style: String = "cosmic"): Bitmap? {
    // 自定义图片：用户导入/圆形截取后的成品（PNG 带透明通道）
    if (style == "custom") {
        try {
            val f = java.io.File(ctx.filesDir, "bh_custom.png")
            if (f.exists() && f.length() > 200) {
                android.graphics.BitmapFactory.decodeFile(f.absolutePath)?.let { return it }
            }
        } catch (t: Throwable) {
            Logs.e("HoleFx", t, "自定义黑洞图片读取失败，回退内置")
        }
    }
    val asset = when (style) {
        "lotus" -> "bh/skin_lotus.webp"
        "legacy" -> "bh/skin_soft.png"   // 测试/兜底用，不在设置里暴露
        else -> "bh/skin_cosmic.webp"
    }
    try {
        ctx.assets.open(asset).use { return android.graphics.BitmapFactory.decodeStream(it) }
    } catch (t: Throwable) {
        // 旧皮肤兜底：至少不能没有洞
        try {
            ctx.assets.open("bh/skin_soft.png").use { return android.graphics.BitmapFactory.decodeStream(it) }
        } catch (t2: Throwable) {
            Logs.e("HoleFx", t2, "黑洞皮肤载入失败（" + asset + " / bh/skin_soft.png）")
            return null
        }
    }
}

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

    /** 编辑器吞噬结束后是否自动收起洞（首页常驻洞不要用） */
    var hideAfterSuck = false

    // ── 吞噬动画的时间轴（按字数放慢，而不是每帧固定 +8%）──
    private var suckStartNs = 0L
    private var suckDuration = 1.6f
    private var sweepTargetR = 0f

    /** 本次吞噬的总时长（毫秒）：编辑页用它把“正文回流”延后到动画结束 */
    val lastSuckMs: Long get() = (suckDuration * 1000f).toLong()

    /** 盘面图案相位（0..1）—— "盘在流"的观感来自它 */
    private var spin = 0f

    /** 上一帧有没有画过洞（用来"再刷一帧擦掉鬼影"） */
    private var lastPainted = false

    /** ★ 真实时间基准（帧率无关）—— 120Hz 屏上别让速度翻倍 */
    private var lastNanos = 0L

    /** 5 个语义槽的颜色（由调用方从 Palette/Settings 灌进来） */
    var cVoid = 0xFF0A0A12.toInt()
    var cRing = 0xFFE4F2FF.toInt()
    var cIn = 0xFF96D2F0.toInt()
    var cOut = 0xFF66CCFF.toInt()
    var cGlow = 0xFF8C9BAF.toInt()

    /** 被吞文字的颜色（默认墨色；由编辑器传入 currentTextColor） */
    var glyphColor = 0xFF23201A.toInt()

    /** 吸积盘相对视界的外缘倍数 */
    var diskOuter = 3.1f

    /** 「被指到」时鼓一下（首页拖东西靠近洞口时用） */
    var flare = 1f

    /** 首页/预览的同心环是否自转（相邻环方向相反） */
    var ringSpin = false
    private var ringPhase = 0f
    private val ringPath = Path()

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
        // 被吞时的轨道/自转参数
        var rot = 0f             // 自转角（弧度）
        var orbit = 0f           // 绕洞转角（弧度）
        var lineA = 0f           // 排队后的目标角（共同轨道上的位置）
        var delay = 0f
        var life = 2.5f
        var dir = 1f
    }

    private val pool = ArrayList<G>(MAX_GLYPHS)
    private val glyphs = ArrayList<G>(MAX_GLYPHS)

    /** 错峰：字按顺序起飞，像瀑布一样 */
    private var stagger = 0f

    private val matrix = Matrix()
    private val drawPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val solid = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    /** 每条环带上的移动高光：让“不同转速”真的看得出来 */
    private val bandGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val bandGlowRect = RectF()
    /** 吞噬时黑色核心里的蓝色速度线/箭头 */
    private val speedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val speedClip = Path()
    private val speedPath = Path()

    /** 同心环转速倍数：吞噬时短暂加快 */
    var ringSpeed = 1f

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

    /**
     * **瞬移**：位置与目标一起落定（召唤、程序摆放、拖拽落点用）。
     * ★ 一起落定很重要 —— 否则"跟手"会把她从旧位置一路追过来，召唤时就会看到一颗飞行的洞。
     * **挪完记得调 [clampInto]**，否则会贴边被切掉。
     */
    fun moveTo(x: Float, y: Float) {
        cx = x
        cy = y
        tx = x
        ty = y
    }

    /**
     * **落定**：把「视觉中心」收成「逻辑中心」。
     *
     * 绘制用的是 `cx + driftX`，抓取/持久化用的是 `cx`。如果不收，拖过一次之后
     * 两者会永久差一个漂移量：下一次抓洞可能抓空，保存的位置也会和看到的位置差一截。
     * 松手 / 吞完时调它 —— 洞停在现在看起来的位置，不会回弹。
     */
    fun settle() {
        val vx = cx + driftX
        val vy = cy + driftY
        cx = vx
        cy = vy
        tx = vx
        ty = vy
        driftX = 0f
        driftY = 0f
        driftT = 0f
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
    /**
     * 把一段文字交给黑洞。
     *
     * ★★ **A 的做法（照那个视频）**：字**站在原处不动**。
     *   子窗量了视频 10 帧：固定"倍数"上互相关 = **0.0°/s**（相关 0.75）——
     *   **它几乎不转**；它做的是「**光晕推过去、逐字覆盖**」。
     *   所以这里只**采一次位置**，之后一帧都不用再动它 —— 被半径扫到就不画。
     *
     * ⚠️ 必须在正文删除**之前**调用（位置要从 Layout 上现场采，和燃烧同一个套路）。
     */
    fun suck(
        src: CharSequence, layout: Layout, from: Int, to: Int,
        fontPx: Float, tf: android.graphics.Typeface?,
        offX: Float = 0f, offY: Float = 0f
    ) {
        val n = to - from
        if (n <= 0) return
        clear()                         // 上一次没演完的，不叠在一起
        // 注意：不要在这里累计 eatenTotal —— setRadius() 会用 grownRadius() 取初始值，
        // 累计后下一次预览/吞噬就不再是「小洞起步」了。长大交给下面的动画进度。
        val cx0 = hx()
        val cy0 = hy()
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
            g.used = true
            g.r0 = sqrt((x - cx0) * (x - cx0) + (y - cy0) * (y - cy0))
            g.a0 = atan2(y - cy0, x - cx0)
            g.dir = 1f
            // 统一顺时针；字按阅读顺序排到同一条轨道线上（lineA），不再各自乱飞
            g.rot = 1.5f * TWO_PI
            g.orbit = 2.8f * TWO_PI
            g.lineA = -Math.PI.toFloat() / 2f + i * 0.045f
            g.delay = (i * 0.012f).coerceAtMost(0.9f)
            glyphs.add(g)
            i++
        }
        // 放慢：少量字约 4.2s，大量字最多 6s；给文字留下“绕洞 + 自转”的时间
        suckDuration = (3.8f + n * 0.004f).coerceIn(4.2f, 6.0f)
        for (g in glyphs) g.life = suckDuration
        suckStartNs = System.nanoTime()
        lastNanos = 0L
        // ★ 最终大小只看**吞掉多少字**，不再看选区在屏幕上跨多远。
        //   十几个字只长大一点点；90 字以上才接近上限。
        // ★ 不要吞十几个字就接近最大：以 260 字左右为满档（旧版 90 字就满了）
        val growK = (n / 260f).coerceIn(0f, 1f)
        sweepTargetR = radiusMin + (radiusMax - radiusMin) * growK
    }

    /** 从对象池取一个（每帧零分配） */
    private fun obtain(): G {
        for (g in pool) if (!g.used) return g
        val g = G()
        pool.add(g)
        return g
    }

    /** 洞中心的**实际**位置（含漂移） */
    private fun hx() = cx + driftX
    private fun hy() = cy + driftY

    /** 给外部（首页删除判定）用的实际中心：必须和屏幕上画的那颗一致 */
    fun visualCx(): Float = cx + driftX
    fun visualCy(): Float = cy + driftY

    /** 当前画出来的核半径（和 drawHole 的 rc 同口径） */
    fun currentCoreRadius(): Float =
        radius * flare * (1f - 0.26f * dormant.coerceIn(0f, 1f))

    /**
     * 吞噬时黑色核心里的蓝色速度线 + 向内箭头。
     * 只在 cosmic 皮肤上画；莲华没有黑核，不画。
     */
    fun drawSuckSpeedLines(canvas: Canvas, cx0: Float, cy0: Float, rc: Float, p: Float) {
        if (style == "lotus" || style == "custom" || rc < 4f) return
        val q = sin(p.coerceIn(0f, 1f) * Math.PI.toFloat())
        if (q < 0.05f) return
        val alpha = (165f * q).toInt().coerceIn(0, 255)
        speedPaint.strokeWidth = (rc * 0.018f).coerceAtLeast(density * 0.9f)
        canvas.save()
        speedClip.reset()
        speedClip.addCircle(cx0, cy0, rc * 0.97f, Path.Direction.CW)
        canvas.clipPath(speedClip)
        val arrows = 8
        val spin = p * TWO_PI * 1.15f
        val curve = 0.92f
        for (i in 0 until arrows) {
            val a = i * TWO_PI / arrows + spin
            val r0 = rc * 0.90f
            val r1 = rc * 0.22f
            val a2 = a - curve
            val ox = cx0 + cos(a) * r0
            val oy = cy0 + sin(a) * r0
            val ix = cx0 + cos(a2) * r1
            val iy = cy0 + sin(a2) * r1
            val mr = (r0 + r1) * 0.5f
            val ma = a - curve * 0.5f
            val qx = cx0 + cos(ma) * mr
            val qy = cy0 + sin(ma) * mr

            speedPaint.color = withA(if (i % 3 == 0) cRing else cOut, alpha)
            speedPath.reset()
            speedPath.moveTo(ox, oy)
            speedPath.quadTo(qx, qy, ix, iy)
            canvas.drawPath(speedPath, speedPaint)

            // 内端箭头：沿曲线末端的切线画两条倒钩，指向洞心
            val tan = atan2(iy - qy, ix - qx)
            val ah = rc * 0.10f
            val back = tan + Math.PI.toFloat()
            canvas.drawLine(
                ix, iy,
                ix + cos(back + 0.34f) * ah, iy + sin(back + 0.34f) * ah,
                speedPaint
            )
            canvas.drawLine(
                ix, iy,
                ix + cos(back - 0.34f) * ah, iy + sin(back - 0.34f) * ah,
                speedPaint
            )
        }
        canvas.restore()
    }

    /**
     * 整颗洞 + 正在飞的字一起平移。
     * 编辑页滚动时，洞和字的坐标都是「视图坐标」，必须跟着滚动量一起挪，
     * 否则洞会留在旧位置（看起来就是“字没了、洞要滚一下才找得到”）。
     */
    fun shiftBy(dx: Float, dy: Float) {
        if (!dx.isFinite() || !dy.isFinite()) return
        cx += dx
        cy += dy
        if (tx.isFinite()) tx += dx
        if (ty.isFinite()) ty += dy
        for (g in glyphs) {
            g.ox += dx
            g.oy += dy
        }
    }

    /** 推进并绘制。返回 true = **还有东西在动**（宿主请再刷一帧）。 */
    fun draw(canvas: Canvas): Boolean {
        val following = followStep()

        // ★ 真实时间（帧率无关）—— 和首页那颗同一个教训：120Hz 屏上别让速度翻倍
        val now = System.nanoTime()
        val dt = if (lastNanos == 0L) FRAME
        else ((now - lastNanos) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.05f)
        lastNanos = now

        val hasGlyphs = glyphs.isNotEmpty()
        val paintHole = hasGlyphs || alwaysVisible

        if (!paintHole) {
            lastNanos = 0L
            // ★ 上一帧画过洞、这一帧不该画了 → **再刷一帧把那个洞擦掉**。
            //   EditText 没有背景、框架不会自动清屏；少了这一步会在正文上留下黑洞"鬼影"。
            if (lastPainted) {
                lastPainted = false
                return true
            }
            return false
        }
        lastPainted = true
        if (ringSpin) ringPhase = (ringPhase + dt * ringSpeed) % 3600f

        // ★ 按「吞噬动画进度」长大，慢一点：smoothstep 前段几乎不涨，后段才张开
        var suckP = 0f
        if (hasGlyphs && suckStartNs > 0L) {
            val elapsed = ((now - suckStartNs) / 1_000_000_000.0).toFloat().coerceAtLeast(0f)
            val p = (elapsed / suckDuration).coerceIn(0f, 1f)
            suckP = p
            val ease = p * p * (3f - 2f * p)
            radius = radiusMin + (sweepTargetR - radiusMin) * ease
            // 吞噬时洞稍微鼓一点、环转快一点
            flare = 1f + 0.08f * sin(p * Math.PI.toFloat())
            ringSpeed = 1f + 2.0f * sin(p * Math.PI.toFloat())
        }

        if (hasGlyphs || drift) {
            val k = (radius / radiusMin).coerceIn(1f, 6f)
            driftT += dt * (0.7f + (k - 1f) * 0.55f)
            val amp = radius * 0.30f
            driftX = sin(driftT * 1.7f) * amp
            driftY = cos(driftT * 1.1f) * amp * 0.6f
        }

        // ★ 字不再“站着等被盖住”：先飞到洞口附近的轨道，绕洞转、同时自转，
        //   再螺旋向内；最后被视界遮掉。角度由闭式公式算，帧率无关。
        val hx0 = hx()
        val hy0 = hy()
        if (hasGlyphs) {
            val elapsed = ((now - suckStartNs) / 1_000_000_000.0).toFloat().coerceAtLeast(0f)
            val it = glyphs.iterator()
            while (it.hasNext()) {
                val g = it.next()
                val p = ((elapsed - g.delay) / g.life.coerceAtLeast(0.2f)).coerceIn(0f, 1f)
                if (p >= 1f) {
                    g.used = false
                    it.remove()
                    continue
                }
                drawOrbitingGlyph(canvas, g, p, hx0, hy0)
            }
        }

        // 洞最后画（视界压掉一切）
        drawHole(canvas)
        if (hasGlyphs) {
            drawSuckSpeedLines(canvas, hx0, hy0, currentCoreRadius(), suckP)
        }

        if (glyphs.isEmpty() && hideAfterSuck) {
            alwaysVisible = false
            hideAfterSuck = false
            ringSpeed = 1f
            flare = 1f
        }
        return glyphs.isNotEmpty() || following || ringSpin
    }

    /**
     * 一个字被吸进去的过程：
     *  - 前 22%：从原位置飞到洞口外缘的轨道；
     *  - 之后：绕洞转 1~2 圈，同时绕自身中心转 1~2 圈；
     *  - 半径越来越小，最后被黑洞视界盖住。
     */
    private fun drawOrbitingGlyph(canvas: Canvas, g: G, p: Float, hx0: Float, hy0: Float) {
        val bmp = glyphBitmap(g.ch, g.size, g.tf) ?: return
        val approach = 0.22f
        val ringR = (radius * 2.8f).coerceAtLeast(g.size * 1.4f)
        val rr: Float
        val ang: Float
        if (p < approach) {
            val q = p / approach
            val e = q * q * (3f - 2f * q)
            rr = g.r0 + (ringR - g.r0) * e
            // 飞向同一条排队线，而不是各自的目标角
            ang = g.a0 + (g.lineA - g.a0) * e
        } else {
            val q = (p - approach) / (1f - approach)
            val e = q * q * (3f - 2f * q)
            rr = ringR * (1f - e)
            // ★ 后段额外多绕一点：字越小、越靠近洞心，转得越多
            val late = ((q - 0.55f) / 0.45f).coerceIn(0f, 1f)
            val lateEase = late * late * (3f - 2f * late)
            ang = g.lineA + g.orbit * (e + 0.55f * lateEase)
        }
        val x = hx0 + cos(ang) * rr
        val y = hy0 + sin(ang) * rr
        // 一路缩到 0，不是留 35% 再淡出
        val sc = (1f - p).coerceAtLeast(0f)
        val alpha = if (p > 0.80f) {
            (1f - (p - 0.80f) / 0.20f).coerceIn(0f, 1f)
        } else 1f

        drawPaint.colorFilter = null
        drawPaint.alpha = (alpha * 255f).toInt().coerceIn(0, 255)
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(Math.toDegrees((g.rot * p).toDouble()).toFloat())
        canvas.scale(sc, sc)
        canvas.drawBitmap(bmp, -bmp.width / 2f, -bmp.height / 2f, drawPaint)
        canvas.restore()
    }


    // ───────────────── 皮肤：她定案的那张蓝图裁下来的位图 ─────────────────
    //
    // 路线 B（子窗给的）：**不重画**。把她那张图里的洞裁成一张皮肤位图，按核半径缩放贴到纸上
    //   → **外形 100% 是原图**（4 层柔光全在、天然是正圆）。
    //
    // ★ 一个被纠正过的判断：前几轮我对的是 **Ghostty 那张「侧看的倾斜盘」**（b/a≈0.55），
    //   所以复刻成了**椭圆** ✗ —— 她问「为啥复刻成椭圆」。她定案的这张是**正对着看**：
    //   实测宽/高 = 1.033 → **正圆** ✓ 椭圆那套只属于旧参照。
    //
    // ⚠️ radius 的含义已改：**现在指「核半径 Rc」**（不再是原来的「视界半径」）。
    //   皮肤位图的半边跨度 = 3.6 × Rc（裁图时定死），外圈羽化到 3.0Rc。
    /** 皮肤风格：cosmic（默认，星环/星尘）或 lotus（莲华，不旋转） */
    var style = "cosmic"

    /** 皮肤位图；2048 原图，half = 3.4 × 核半径 */
    private var skin: Bitmap? = null
    /** 皮肤半边跨度（× 核半径）；2048 全图取 3.4（缩小整颗外圈）；旧 skin_soft 兜底同样 3.4 */
    var skinSpan = 3.4f
    private val skinPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    /** 收回：清掉所有被吞的字、半径回到初始 */
    fun resetAll() {
        clear()
        radius = radiusMin
        lastPainted = false
        lastNanos = 0L
    }

    fun setSkin(b: Bitmap?, span: Float = skinSpan) {
        skin = b
        skinSpan = span
    }

    // ───────────── 跟手：每帧只走「剩余距离的 20%」（用户：慢 20%）─────────────
    //
    // ★ 这一个机制同时解释用户的两句话：
    //   「按住时她有移动速度限制，会慢一些（20%）」 ← 她永远落在指尖后面
    //   「我松开手指，她会位移到我松开前的地方」     ← 松手时**目标不变**，她继续走完剩下的
    //   **一个机制，两种表现。**
    private var tx = Float.NaN
    private var ty = Float.NaN

    fun setTarget(x: Float, y: Float) {
        tx = x
        ty = y
    }

    /** 走一步跟手。返回 true = 还没到位（宿主请继续刷帧）。 */
    private fun followStep(): Boolean {
        if (tx.isNaN() || ty.isNaN()) return false
        val dx = tx - cx
        val dy = ty - cy
        if (abs(dx) < 0.6f && abs(dy) < 0.6f) {
            cx = tx
            cy = ty
            return false
        }
        cx += dx * FOLLOW
        cy += dy * FOLLOW
        return true
    }

    /** 洞本体：贴皮肤。休眠时略缩 + 变淡。 */
    private fun drawHole(canvas: Canvas) {
        val d = dormant.coerceIn(0f, 1f)
        val rc = radius * flare * (1f - 0.26f * d)
        if (rc < 0.5f) return
        val b = skin
        if (b == null) {
            // 皮肤位图异常时，至少画一个实心事件视界
            solid.style = Paint.Style.FILL
            solid.color = cVoid
            solid.alpha = ((1f - 0.35f * d) * 255f).toInt().coerceIn(0, 255)
            canvas.drawCircle(cx + driftX, cy + driftY, rc * 0.92f, solid)
            return
        }
        val ccx = cx + driftX
        val ccy = cy + driftY
        val half = rc * skinSpan
        val dim = 1f - 0.66f * d
        skinPaint.alpha = (255 * dim).toInt().coerceIn(0, 255)
        val k = half * 2f / b.width

        if (!ringSpin) {
            canvas.save()
            canvas.translate(ccx - half, ccy - half)
            canvas.scale(k, k)
            canvas.drawBitmap(b, 0f, 0f, skinPaint)
            canvas.restore()
        } else {
            // ★ 同心环各自转，相邻环方向相反，而且速度差拉大：
            //   新皮肤本身很径向对称，如果只切 4 段、速度又接近，看起来会像“一起转/没转”。
            val bands = floatArrayOf(0f, 0.24f, 0.32f, 0.40f, 0.50f, 0.64f, 0.80f, 1f)
            val speeds = floatArrayOf(-16f, 26f, -36f, 44f, -24f, 15f, -10f)   // 度/秒
            for (i in 0 until bands.size - 1) {
                val inner = bands[i] * half
                var outer = bands[i + 1] * half
                if (i < bands.size - 2) outer += 1.2f       // 轻微重叠，避免环缝
                if (outer <= inner + 0.5f) continue

                ringPath.reset()
                ringPath.fillType = Path.FillType.EVEN_ODD
                ringPath.addCircle(ccx, ccy, outer, Path.Direction.CW)
                if (inner > 0.5f) ringPath.addCircle(ccx, ccy, inner, Path.Direction.CW)

                canvas.save()
                canvas.clipPath(ringPath)
                canvas.rotate(ringPhase * speeds[i], ccx, ccy)
                canvas.translate(ccx - half, ccy - half)
                canvas.scale(k, k)
                canvas.drawBitmap(b, 0f, 0f, skinPaint)
                canvas.restore()
            }

            // 每段环带再叠一条很淡的移动高光：肉眼能看出各段转速不同。
            // ★ 最外圈（0.80–1.0）不画高光：它正好落在半透明边界上，
            //   会变成一条“蓝色不完整圆环”，看起来像多出来的东西。
            for (i in 1 until bands.size - 2) {
                val inner = bands[i] * half
                val outer = bands[i + 1] * half
                val mid = (inner + outer) / 2f
                if (mid < rc * 0.9f) continue
                val w = ((outer - inner) * 0.22f).coerceAtLeast(density * 0.7f)
                bandGlow.strokeWidth = w
                bandGlow.color = withA(if (i % 2 == 0) cRing else cOut, (48f * dim).toInt())
                bandGlowRect.set(ccx - mid, ccy - mid, ccx + mid, ccy + mid)
                val start = ringPhase * speeds[i] + i * 53f
                canvas.drawArc(bandGlowRect, start, 68f, false, bandGlow)
            }
        }

        // ★ 事件视界不再是写死的纯黑：用当前色系里「视界」槽的颜色，
        //   并在非默认配色下混入盘外色，得到同色系的深色核心。
        //   默认「冰蓝」仍保持原来的近黑，避免把现有外观改脏。
        //   莲华皮肤本身没有黑洞核心，不盖这层。
        if (style != "lotus" && style != "custom") {
            solid.style = Paint.Style.FILL
            solid.color = coreColor()
            solid.alpha = (255 * dim).toInt().coerceIn(0, 255)
            canvas.drawCircle(ccx, ccy, rc * 0.985f, solid)
        }
    }

    /** 默认配色下保持原来的近黑；换过色系后，核心换成该色系的深色。 */
    private fun coreColor(): Int {
        val p = Palette.PRESETS[0].colors
        val isDefault =
            cVoid == p[Palette.Slot.VOID] &&
                cRing == p[Palette.Slot.RING] &&
                cIn == p[Palette.Slot.DISK_IN] &&
                cOut == p[Palette.Slot.DISK_OUT] &&
                cGlow == p[Palette.Slot.GLOW]
        if (isDefault) return cVoid
        // 用户明确挑了一个不黑的「视界」色 → 尊重它；仍是近黑才自动配同色系深色
        val lr = (cVoid shr 16) and 0xFF
        val lg = (cVoid shr 8) and 0xFF
        val lb = cVoid and 0xFF
        val lum = (0.299f * lr + 0.587f * lg + 0.114f * lb) / 255f
        if (lum > 0.075f) return cVoid
        return blendArgb(cVoid, cOut, 0.35f)
    }

    private fun blendArgb(a: Int, b: Int, t: Float): Int {
        val q = t.coerceIn(0f, 1f)
        val ar = (a shr 16) and 0xFF
        val ag = (a shr 8) and 0xFF
        val ab = a and 0xFF
        val br = (b shr 16) and 0xFF
        val bg = (b shr 8) and 0xFF
        val bb = b and 0xFF
        val r = (ar + (br - ar) * q).toInt().coerceIn(0, 255)
        val g = (ag + (bg - ag) * q).toInt().coerceIn(0, 255)
        val bl = (ab + (bb - ab) * q).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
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
        val key = ch.code.toString() + "@" + fontPx.toInt() + "@" + (tf?.hashCode() ?: 0) + "@" + glyphColor
        bmpCache[key]?.let { return it }
        if (bmpCache.size > 512) bmpCache.clear()
        return try {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = fontPx
                typeface = tf
                color = glyphColor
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
        /** 跟手系数：每帧只走剩余距离的 20%（用户：慢 20%） */
        const val FOLLOW = 0.20f
        const val MAX_GLYPHS = 600
        const val FRAME = 0.016f
        const val TWO_PI = 6.2831855f
        /** ★ 长大速率：+8.0%/秒 —— 视频实测（首帧核占画幅高 12.5%，10 秒后 21.6%） */
        const val GROW_PER_SEC = 0.080f

        /** "被扫到"的半径 = 核半径 × 此系数（1.0 = 黑核边缘一过，那个字就没了） */
        const val SWEEP_BIAS = 1.0f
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
