package com.sideroca.shinian

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 首页那颗「**固定黑洞**」—— 垃圾桶的替身。
 *
 * 它是一个**覆盖层**：
 *  · **不拦触摸**（不可点、不可聚焦）→ 手指照常操作下面的画布
 *  · 洞本体**复用 [HoleFx]**（和编辑器里是同一套绘制、同一套颜色槽）
 *  · 「吞块」**不走位图快照**，而是把那个 View **直接画进来**（canvas + 矩阵）——
 *    所以块本身（带它的背景、文字、圆角）真的会转着被吸进去，而且**零额外内存**
 *
 * 省电：不拖动的时候它只画一帧**静态**的洞（不连续刷帧）；一开始拖，它才活过来。
 */
class HoleView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    val hole = HoleFx(resources.displayMetrics.density).apply {
        val style = Settings.bhStyle()
        this.style = style
        setSkin(loadHoleSkin(context, style), 3.4f)
        ringSpin = style == "cosmic"   // 莲华不旋转；星环默认转
        diskOuter = 3.6f          // 皮肤的跨度 = 3.4 × 核半径（clampInto / 抓取范围都用它）
    }

    /** 拖拽中 = 活起来（漂移 + 连续刷帧）；平时静着 */
    var active = false
        set(v) {
            if (field != v) {
                field = v
                hole.drift = v
                // 松手/吞完：把「视觉中心」收成「逻辑中心」，洞不会回弹，也不会和抓取判定错位
                if (!v) hole.settle()
                refreshFlare()
                if (v) startLens()
                if (!v) clearWarp()
                invalidate()
                if (v) postInvalidateOnAnimation()
            }
        }

    /** 拖动透镜方向：0 = 外扩（透镜），1 = 内拉（吸引） */
    var lensMode = 1
    /** 拖动透镜半径倍数（只影响影响范围，不改洞本身） */
    var lensScale = 1f
    /** 同一半径内的弯折力度；1 = 默认，0 = 几乎看不出，2 = 强烈 */
    var lensStrength = 1f

    /** 黑洞周围的内容（文字/卡片）——引力透镜作用在它上面，洞本体不参与 */
    var lensTarget: View? = null
        set(v) {
            field = v
            if (v != null) startLens() else stopLens()
        }

    private val lens = GravityLens()
    private var lensOn = false

    // ── 拖动洞时的「同一图层」透镜：先把内容拍成一张位图，再用网格做真正的弯曲 ──
    // RenderEffect 在部分机型/父容器上会显得很弱，所以拖动时改用 Canvas.drawBitmapMesh：
    // 文字、卡片、背景都来自同一张快照，洞叠在同一个坐标系里，观感才像“在同一个图层”。
    private var warpBitmap: Bitmap? = null
    private var meshVerts: FloatArray? = null
    private val warpPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val meshCols = 40
    private val meshRows = 56
    /** 拖动快照期间临时藏起来的整页控件（不只是正文：搜索栏/分页/底栏也要一起弯） */
    private val warpHidden = ArrayList<Pair<View, Int>>()
    /** 快照这一帧有没有真的被画出来（画不出来就要把实时层放回来，不能一直藏着） */
    private var warpDrawn = false
    private var warpToken = 0

    private fun captureWarp() {
        val root = parent as? ViewGroup ?: return
        if (root.width <= 0 || root.height <= 0) return
        try {
            // 拖动时只保留一张整页快照：页面上的正文、搜索栏、分页、底栏全部来自同一张图
            if (lensOn) {
                lens.detach()
                lensOn = false
            }
            val wasVisible = visibility
            visibility = View.INVISIBLE
            val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            try {
                root.draw(Canvas(bmp))
            } finally {
                visibility = wasVisible
            }
            warpBitmap?.recycle()
            warpBitmap = bmp
            meshVerts = FloatArray((meshCols + 1) * (meshRows + 1) * 2)

            warpHidden.clear()
            for (i in 0 until root.childCount) {
                val c = root.getChildAt(i)
                if (c === this) continue
                if (c.visibility == View.VISIBLE) {
                    warpHidden.add(c to c.visibility)
                    c.visibility = View.INVISIBLE
                }
            }
            // 安全网：如果这一帧快照没画出来，0.6s 后恢复实时层。
            // 没有它，某次 draw 失败就会让整个首页一直是 INVISIBLE（只剩洞）。
            warpDrawn = false
            val token = ++warpToken
            Diagnostics.event("holeWarp capture bitmap=" + bmp.width + "x" + bmp.height + " hidden=" + warpHidden.size)
            postDelayed({
                if (token == warpToken && warpBitmap != null && !warpDrawn) {
                    Logs.e("HoleView", null, "透镜快照未绘制，恢复实时层")
                    clearWarp()
                }
            }, 600L)
        } catch (t: Throwable) {
            Logs.e("HoleView", t, "捕捉整页透镜快照失败")
            restoreWarpHidden()
            warpBitmap?.recycle()
            warpBitmap = null
            meshVerts = null
        }
    }

    private fun restoreWarpHidden() {
        for ((v, vis) in warpHidden) {
            try {
                v.visibility = vis
            } catch (t: Throwable) {
            }
        }
        warpHidden.clear()
    }

    private fun clearWarp() {
        warpToken++
        warpDrawn = false
        if (warpBitmap != null) Diagnostics.event("holeWarp clear hidden=" + warpHidden.size)
        warpBitmap?.recycle()
        warpBitmap = null
        meshVerts = null
        restoreWarpHidden()
        if (isAttachedToWindow && lensTarget != null && !lensOn) startLens()
    }

    /** 用网格把快照绕洞弯折：径向拉伸 + 轻微旋涡；洞外保持原样 */
    private fun drawWarp(canvas: Canvas) {
        val bmp = warpBitmap ?: return
        val verts = meshVerts ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 1f || h <= 1f) return
        val cx = hole.visualCx()
        val cy = hole.visualCy()
        val baseR = hole.radius * hole.diskOuter * 3.15f
        val R = (baseR * lensScale)
            .coerceAtLeast(150f * resources.displayMetrics.density)
        // 正号 = 外扩（背景被推离洞）；负号 = 内拉（内容朝洞心收）
        val strength = R * 0.30f * lensStrength.coerceIn(0f, 2f) *
            (if (lensMode == 1) -1f else 1f)
        val swirl = (if (lensMode == 1) 0.46f else 0.34f) *
            lensStrength.coerceIn(0f, 2f)
        var k = 0
        for (row in 0..meshRows) {
            val sy = h * row / meshRows
            for (col in 0..meshCols) {
                val sx = w * col / meshCols
                val dx = sx - cx
                val dy = sy - cy
                val r = kotlin.math.sqrt(dx * dx + dy * dy)
                if (r > R || r < 0.001f) {
                    verts[k++] = sx
                    verts[k++] = sy
                } else {
                    val q = r / R
                    val fall = 1f - q
                    val pull = strength * fall * fall
                    val ang = kotlin.math.atan2(dy, dx) + swirl * fall * fall
                    // 内拉时 r - pull 可能小于 0：夹到洞心，别让采样跑出画布
                    val rr = (r + pull).coerceIn(0.5f, R * 1.35f)
                    verts[k++] = cx + kotlin.math.cos(ang) * rr
                    verts[k++] = cy + kotlin.math.sin(ang) * rr
                }
            }
        }
        canvas.drawBitmapMesh(bmp, meshCols, meshRows, verts, 0, null, 0, warpPaint)
    }

    private fun startLens() {
        val t = lensTarget ?: return
        lens.attach(t)
        lensOn = true
        updateLens()
    }

    /** 首页摆好洞之后调用：让透镜**常驻**，不是只有手指按住时才出现 */
    fun refreshLens() {
        if (lensTarget != null) {
            if (!lensOn) startLens() else updateLens()
        }
    }

    private fun updateLens() {
        if (!lensOn) return
        val t = lensTarget ?: return
        // 洞中心换算到目标 View 的局部坐标（首页 mainContent 与 HoleView 同原点）
        val hx = hole.visualCx()
        val hy = hole.visualCy()
        val loc = IntArray(2)
        val tloc = IntArray(2)
        getLocationOnScreen(loc)
        t.getLocationOnScreen(tloc)
        val cx = hx + (loc[0] - tloc[0])
        val cy = hy + (loc[1] - tloc[1])
        val r = (hole.radius * hole.diskOuter * 2.75f)
            .coerceAtLeast(104f * resources.displayMetrics.density)
        lens.update(
            cx, cy, r,
            strength = 0.68f * lensStrength.coerceIn(0f, 2f),
            swirl = 0.20f * lensStrength.coerceIn(0f, 2f)
        )
    }

    private fun stopLens() {
        lens.detach()
        lensOn = false
        lensTarget?.invalidate()
    }

    /** 拖到洞口附近 = 鼓一下 */
    var hot = false
        set(v) {
            if (field != v) {
                field = v
                refreshFlare()
                invalidate()
            }
        }

    /**
     * 三档大小：
     *  · idle：flare=1 + dormant 的 0.74 收缩 → 最小；
     *  · 移动黑洞/投喂：flare=0.92（比原来第二档略小）；
     *  · 靠近洞口 hot：flare=1.16（拖动经过时鼓一下，投喂瞬间会归零）。
     */
    private fun refreshFlare() {
        hole.flare = when {
            hot -> 1.16f
            active -> 0.92f
            else -> 1f
        }
    }

    // ── 正在被吞的块（拖拽本来就是单指，同一时刻只会有一个）──
    private var eaten: View? = null
    private var eatenT = 0f
    private var eatenR0 = 1f
    private var eatenA0 = 0f
    private var eatenW = 1
    private var eatenH = 1
    /** 被吞块在画布上的缩放（rowsBox.scaleX）；用来让动画起点/大小和拖拽时看到的完全一致 */
    private var eatenPs = 1f
    // 首页吞噬动画参数（设置页可调；每次 suck 时从 Settings 读取）
    private var eatDurationSec = 5.0f
    private var eatBaseTurns = 3.4f
    private var eatExtraTurns = 1.8f
    private var eatFinalTurns = 1.8f
    private var eatFinalStart = 0.84f
    private var eatRadiusPow = 0.50f
    private var onEatenDone: (() -> Unit)? = null

    /**
     * ★ 用**真实时间**推进，不用"每帧 1/60 秒"。
     *   后者在 120Hz 屏上会让速度**直接翻倍** —— 那多半也是用户觉得"太快"的一部分原因。
     */
    private var lastNanos = 0L
    /** 休眠/苏醒过渡的真实时间基准（固定 1/60 在 120Hz 上会快一倍） */
    private var lastDormantNanos = 0L

    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val trailRect = RectF()
    private val camera = Camera()
    private val cardMatrix = Matrix()

    init {
        // ★ 必须 clickable=true 才收得到触摸；但 onTouchEvent 里**只有点在洞上才吃**，
        //   点在别处返回 false → 事件会继续往下传给画布（俯视层照样能穿透）
        isClickable = true
        isFocusable = false
        hole.alwaysVisible = true          // 首页这颗是常驻的
        hole.drift = false                 // 平时不动
        hole.dormant = 1f                  // ★ 平时是**休眠态**（黑点 + 极淡的环）
        hole.ringSpin = true               // 同心环常驻自转（相邻环反向）
    }

    /** 正按着洞在拖 */
    private var holding = false
    /** 按下点与洞中心的偏移：拖动时保持这个偏移，别让洞心闪到手指底下 */
    private var dragOffX = 0f
    private var dragOffY = 0f

    /**
     * **手指拖洞**。
     *
     * ★ 关键：**点在洞上才接**，点在别处一律返回 false ——
     *   Android 的派发是"先给最上面的孩子、它不要就给下一个"，
     *   所以点在别处时事件会自然落到下面的画布上 ✓
     */
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val vx = hole.visualCx()
        val vy = hole.visualCy()
        val dx = e.x - vx
        val dy = e.y - vy
        val grab = (hole.radius * 1.35f).coerceAtLeast(20f * resources.displayMetrics.density)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (dx * dx + dy * dy > grab * grab) return false     // 不在洞上 → 放行给画布
                holding = true
                // 保持“手指落点 → 洞心”的原始偏移：不再把洞心吸到手指正下方
                dragOffX = vx - e.x
                dragOffY = vy - e.y
                active = true                                          // 拖的时候它醒着
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // 第二根手指落下 = 用户要捏合缩放，不是要拖洞。
                // 立刻松开洞（active=false 会 settle + 恢复实时层），让 ScaleGestureDetector 接管。
                if (holding) {
                    holding = false
                    active = false
                }
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!holding) return false
                // 真正开始拖动后才拍快照；轻点洞不会闪一下
                if (warpBitmap == null) captureWarp()
                // ★ 不直接搬她 —— 只更新「目标」，由 followStep 每帧走 20%：
                //   按住时她落在指尖后面（用户："慢一些，慢 20%"），
                //   松手时目标不变，她自己走完剩下的（用户："位移到我松开前的地方"）。
                hole.setTarget(e.x + dragOffX, e.y + dragOffY)
                hole.clampInto(width, height, 4f * resources.displayMetrics.density)
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!holding) return false
                holding = false
                active = false
                clearWarp()
                if (width > 0 && height > 0) {
                    // active=false 已经 settle：这里 cx/cy 就是屏幕上看到的洞心
                    Settings.setBhPos(hole.cx / width, hole.cy / height)   // 拖过就记住
                }
                return true
            }
        }
        return holding
    }

    /** 离开首页/回首页时把临时拖动状态收干净：松手、落定、恢复实时层，绝不留快照 */
    fun cancelTransient() {
        holding = false
        Diagnostics.event("hole cancelTransient " + debugState())
        // 吞噬动画中途离开：把被吞的块放回去；删除确认框还没弹，数据未动
        val e = eaten
        if (e != null) {
            e.alpha = 1f
            e.visibility = View.VISIBLE
            eaten = null
            onEatenDone = null
        }
        hole.ringSpeed = 1f
        active = false
        clearWarp()
    }

    /** 给运行监测看的紧凑状态（不参与绘制） */
    fun debugState(): String =
        "hole active=" + active +
            " holding=" + holding +
            " hot=" + hot +
            " dormant=" + String.format(java.util.Locale.CHINA, "%.2f", hole.dormant) +
            " warp=" + (warpBitmap != null) +
            " hidden=" + warpHidden.size +
            " eaten=" + (eaten != null) +
            " r=" + hole.radius.toInt() +
            " cx=" + hole.cx.toInt() +
            " cy=" + hole.cy.toInt()

    /**
     * 把一个块交给黑洞吃掉。
     *
     * @param v      被吞的视图（会先被设为 INVISIBLE，由动画"代画"它）
     * @param fromX/fromY 动画起点（HoleView 本地坐标）；NaN = 用原视图当前屏幕位置
     * @param onDone 吞完的回调 —— 由调用方决定这个块是**删掉**还是**复原**
     */
    fun suck(
        v: View,
        fromX: Float = Float.NaN,
        fromY: Float = Float.NaN,
        onDone: () -> Unit
    ) {
        // 投喂时只升到「移动黑洞」那档：不要因为 hot 的 1.16 倍flare再鼓成第三档
        hot = false
        eaten = v
        onEatenDone = onDone
        eatenT = 0f
        // 设置页的动画参数：每次开始吞噬时读取一次，动画过程中不再反复读 prefs
        eatDurationSec = Settings.bhEatDuration()
        eatBaseTurns = Settings.bhEatBaseTurns()
        eatExtraTurns = Settings.bhEatExtraTurns()
        eatFinalTurns = Settings.bhEatFinalTurns()
        eatFinalStart = Settings.bhEatFinalStart()
        eatRadiusPow = Settings.bhEatRadiusPow()
        // 块在 rowsBox 里被画布缩放过；吞的时候也要按同样的视觉大小起飞，不能突然变回 1×
        eatenPs = ((v.parent as? View)?.scaleX ?: 1f).coerceIn(0.05f, 4f)
        eatenW = (v.width * eatenPs).toInt().coerceAtLeast(1)
        eatenH = (v.height * eatenPs).toInt().coerceAtLeast(1)

        val a = IntArray(2)
        v.getLocationInWindow(a)
        val b = IntArray(2)
        getLocationInWindow(b)
        val bx = if (fromX.isFinite()) fromX else (a[0] - b[0]) + eatenW / 2f
        val by = if (fromY.isFinite()) fromY else (a[1] - b[1]) + eatenH / 2f
        val dx = bx - hole.cx
        val dy = by - hole.cy
        eatenR0 = sqrt(dx * dx + dy * dy)
            .coerceAtLeast(hole.radius * 1.35f)
        eatenA0 = atan2(dy, dx)

        v.visibility = View.INVISIBLE
        lastNanos = 0L                 // 从 0 起算真实时间
        active = true
        // 吞块时洞心保持稳定，只做尺寸/环速脉冲；drift 留给“拖洞”本身
        hole.drift = false
        invalidate()
    }

    /** 取消吞噬（用户点了"取消"）—— 把块放回去 */
    fun unSuck() {
        eaten?.visibility = View.VISIBLE
        eaten = null
        onEatenDone = null
        hole.ringSpeed = 1f
        active = false
    }

    private data class SuckPose(
        val r: Float,
        val ang: Float,
        val rot: Float,
        val yaw: Float,
        val pitch: Float,
        val scale: Float,
        val fade: Float,
        val stretch: Float
    )

    private fun smooth01(x: Float): Float {
        val t = x.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /**
     * 首页吞噬轨迹（参照视频）：
     *  · 松手后先带一点角度滑到轨道，而不是直直插进去；
     *  · 在约 3R 的轨道上绕 3 圈多，卡片跟着轨道转向；
     *  · 最后螺旋收紧到洞心，缩到最小、淡出。
     */
    private fun suckPose(p0: Float): SuckPose {
        val p = p0.coerceIn(0f, 1f)
        // 水面漩涡：起始半径至少在外围，不贴着核；半径一路连续收紧到 0。
        val startR = minOf(eatenR0, hole.radius * 4.8f)
            .coerceAtLeast(hole.radius * 3.0f)
        val e = p
        // 圈数、末段起点、半径收紧指数都由设置页控制
        val late = smooth01(((p - 0.55f) / 0.45f).coerceIn(0f, 1f))
        val finalSpan = (1f - eatFinalStart).coerceAtLeast(0.05f)
        val finalLate = smooth01(((p - eatFinalStart) / finalSpan).coerceIn(0f, 1f))
        val ang = eatenA0 + eatBaseTurns * TWO_PI * e +
            eatExtraTurns * TWO_PI * late * e +
            eatFinalTurns * TWO_PI * finalLate
        // 半径在 98% 前收到 0；最后 2% 卡片就在洞心继续缩到 0
        val radial = smooth01((p / 0.98f).coerceIn(0f, 1f))
        val r = startR * (1f - radial).pow(eatRadiusPow)

        // 从第 2% 起连续缩到 0：大 → 小 → 完全消失
        val shrink = smooth01((p - 0.02f) / 0.98f)
        val scale = (1f - shrink).coerceAtLeast(0f)
        val fade = if (p < 0.82f) 1f else (1f - (p - 0.82f) / 0.18f).coerceIn(0f, 1f)

        // ★ 对准是一个“贯穿全程”的过程，而不是第一圈就完成：
        //   · 起始时卡片可以是竖直的（rot=0）；
        //   · 之后每一帧都朝“顶边正对圆心”的径向姿态靠近；
        //   · 到最后一刻 p=1 时，误差正好衰减到 0。
        //   误差用最短有向角（±180° 内），所以不会一开头就转过头。
        val base = ang - Math.PI.toFloat() / 2f
        var offset = -(eatenA0 - Math.PI.toFloat() / 2f)
        offset %= TWO_PI
        if (offset > Math.PI.toFloat()) offset -= TWO_PI
        if (offset < -Math.PI.toFloat()) offset += TWO_PI
        val rot = base + offset * (1f - p)

        // 3D 俯仰：约 28°，连续向屏幕内侧倒
        val pitch = 28f * p
        val stretch = 0f
        return SuckPose(r, ang, rot, 0f, pitch, scale, fade, stretch)
    }

    private fun drawEatenAt(canvas: Canvas, v: View, pose: SuckPose, alphaMul: Float) {
        // pose.r/pose.ang 是“文件顶边中点”的轨迹，不是卡片中心。
        // 这样到最后 r=0 时，顶边中点和黑洞圆心重合，卡片再缩到 0 消失。
        val outX = cos(pose.ang)
        val outY = sin(pose.ang)
        val anchorX = hole.visualCx() + outX * pose.r
        val anchorY = hole.visualCy() + outY * pose.r
        val halfH = (v.height / 2f) * eatenPs * pose.scale
        val x = anchorX + outX * halfH
        val y = anchorY + outY * halfH

        canvas.save()
        canvas.translate(x, y)
        // ★ 平面朝向用 Canvas.rotate，方向确定（顺时针正角度）；
        //   不再把 Z 旋转塞进 Camera，避免 Camera 的正负方向把“顶边朝圆心”转反。
        canvas.rotate(Math.toDegrees(pose.rot.toDouble()).toFloat())
        // 沿轨道方向轻微拉长：像被引力扯了一下，但文字还认得出
        canvas.scale(
            eatenPs * pose.scale * (1f + pose.stretch),
            eatenPs * pose.scale * (1f - 0.35f * pose.stretch)
        )
        canvas.translate(-v.width / 2f, -v.height / 2f)

        // 只把 X 俯仰 / Y 翻转交给 Camera（真正的 3D 透视）
        camera.save()
        camera.rotateX(pose.pitch)
        camera.rotateY(pose.yaw)
        camera.getMatrix(cardMatrix)
        camera.restore()
        cardMatrix.preTranslate(-v.width / 2f, 0f)
        cardMatrix.postTranslate(v.width / 2f, 0f)
        canvas.concat(cardMatrix)

        v.alpha = (pose.fade * alphaMul).coerceIn(0f, 1f)
        v.draw(canvas)
        canvas.restore()
    }

    /** 轨道上的淡蓝色光弧（不是黑洞外环，是运动拖尾） */
    private fun drawSuckTrail(canvas: Canvas, pose: SuckPose, p: Float) {
        val alpha = (80f * sin(p.coerceIn(0f, 1f) * Math.PI.toFloat())).toInt().coerceIn(0, 110)
        if (alpha <= 2) return
        val r = pose.r.coerceAtLeast(hole.radius * 1.15f)
        val hx = hole.visualCx()
        val hy = hole.visualCy()
        val start = Math.toDegrees(pose.ang.toDouble()).toFloat() - 58f
        trailPaint.strokeWidth = (r * 0.012f).coerceAtLeast(resources.displayMetrics.density)
        trailPaint.color = hole.cOut
        trailPaint.alpha = alpha
        trailRect.set(hx - r, hy - r, hx + r, hy + r)
        canvas.drawArc(trailRect, start, 58f, false, trailPaint)
        trailPaint.alpha = alpha / 2
        val r2 = r * 1.12f
        trailRect.set(hx - r2, hy - r2, hx + r2, hy + r2)
        canvas.drawArc(trailRect, start + 6f, 42f, false, trailPaint)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        // 拖洞时的整页快照透镜：文字/卡片/背景来自同一张图，真正被网格弯折
        if (warpBitmap != null) {
            drawWarp(canvas)
            warpDrawn = true
        }

        // ── 休眠 ⇄ 苏醒 的平滑过渡（约 0.45 秒）──
        // ★ hot（拖块靠近）只让它醒来，不开启 drift；active（拖洞本身）才漂。
        //   否则拖笔记经过洞口时，drift + settle 会把洞的位置真的挪走。
        val target = if (active || hot) 0f else 1f
        var transitioning = false
        if (abs(hole.dormant - target) > 0.005f) {
            val nowD = System.nanoTime()
            val dtD = if (lastDormantNanos == 0L) 1f / 60f
            else ((nowD - lastDormantNanos) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.05f)
            lastDormantNanos = nowD
            val step = dtD / 0.45f
            hole.dormant = if (hole.dormant < target)
                (hole.dormant + step).coerceAtMost(target)
            else
                (hole.dormant - step).coerceAtLeast(target)
            transitioning = true
        } else {
            lastDormantNanos = 0L
        }

        val e = eaten
        var pose: SuckPose? = null
        var suckP = 0f
        if (e != null) {
            // ★ 真实时间推进（帧率无关）—— 120Hz 屏上不会翻倍
            val now = System.nanoTime()
            val dt = if (lastNanos == 0L) 1f / 60f
            else ((now - lastNanos) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.05f)
            lastNanos = now
            eatenT += dt

            val p = (eatenT / eatDurationSec).coerceIn(0f, 1f)
            suckP = p
            pose = suckPose(p)

            // 洞本身：吞噬时稍微变大、环转更快（不改外环形状）
            val pulse = sin(p * Math.PI.toFloat())
            hole.flare = 1f + 0.10f * pulse
            hole.ringSpeed = 1f + 2.2f * pulse

            if (p >= 1f) {
                eaten = null
                active = false
                hole.ringSpeed = 1f
                // 弹确认框不要在 onDraw 里直接 show（requestLayout during draw）；
                // 这一帧画完再 post，界面不会抖。
                val done = onEatenDone
                onEatenDone = null
                if (done != null) post { done() }
            }
        }

        // 运动光弧放在洞下层：只作为轨道拖尾，不盖黑核
        if (e != null && pose != null) {
            drawSuckTrail(canvas, pose, suckP)
        }

        hole.draw(canvas)
        if (e != null && pose != null) {
            hole.drawSuckSpeedLines(canvas, hole.visualCx(), hole.visualCy(), hole.currentCoreRadius(), suckP)
            // ★ 卡片画在洞的上面：飞进洞口时仍然看得见，
            //   直到缩到最小/淡出；不能再被黑核直接盖掉。没有重影，只有这一张。
            drawEatenAt(canvas, e, pose, 1f)
            e.alpha = 1f
        }

        // 洞移动时，实时把 MainContent 的引力透镜中心跟着挪
        updateLens()

        // 只有"在动"的时候才连续刷帧 —— 平时一帧就够（省电）
        if (eaten != null || active || transitioning || hole.ringSpin) postInvalidateOnAnimation()
    }

    override fun onDetachedFromWindow() {
        stopLens()
        clearWarp()
        super.onDetachedFromWindow()
    }

    private companion object {
        const val TWO_PI = 6.2831855f
    }
}
