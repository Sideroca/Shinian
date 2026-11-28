package com.sideroca.shinian

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import kotlin.math.abs

/**
 * 笔记编辑器里的「黑洞预览」覆盖层。
 *
 * 拖动时拍一张**整页快照**，只在洞周围半径内把快照按网格弯折，再叠黑洞。
 * ★ 不隐藏、不透明化正文：即使预览层没画出来，用户的文字也绝不会消失。
 *
 * 预览是纯视觉的：不删一个字。
 */
class HolePreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    val hole = HoleFx(resources.displayMetrics.density).apply {
        val style = Settings.bhStyle()
        this.style = style
        setSkin(loadHoleSkin(context, style), 3.4f)
        diskOuter = 2.4f
        drift = false
        dormant = 0f
        alwaysVisible = false
        ringSpin = style == "cosmic"
    }

    private val d = resources.displayMetrics.density
    private var showToken = 0
    private var holding = false
    private var dragOffX = 0f
    private var dragOffY = 0f
    private var targetView: View? = null
    private var targetLeft = 0f
    private var targetTop = 0f

    /** 预览透镜方向：0 = 外扩，1 = 内拉；与首页共用设置 */
    var lensMode = 1
    var lensScale = 1f
    var lensStrength = 1f

    private var warpBitmap: Bitmap? = null
    private var meshVerts: FloatArray? = null
    private val warpPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val meshCols = 40
    private val meshRows = 56
    private val warpHidden = ArrayList<Pair<View, Int>>()
    private var hasDrawn = false
    private var recapturing = false
    /** 点右上角 ✕ 收回预览：预览期间整页是快照，工具栏点不到，必须留一个“活”的出口 */
    var onCloseRequest: (() -> Unit)? = null
    private var closePressed = false
    private val closeFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val closeStroke = Paint(Paint.ANTI_ALIAS_FLAG)
    private val closeGlyph = Paint(Paint.ANTI_ALIAS_FLAG)
    private val globalLayout = ViewTreeObserver.OnGlobalLayoutListener {
        if (visibility != VISIBLE || warpBitmap == null || recapturing) return@OnGlobalLayoutListener
        val root = parent as? ViewGroup ?: return@OnGlobalLayoutListener
        val b = warpBitmap ?: return@OnGlobalLayoutListener
        if (root.width != b.width || root.height != b.height) {
            recapturing = true
            restoreWarpHidden()
            post {
                captureRoot()
                recapturing = false
            }
        }
    }

    init {
        isClickable = true
        isFocusable = false
        visibility = GONE
        setWillNotDraw(false)
    }

    fun showAt(screenX: Float, screenY: Float, radius: Float, target: View) {
        val style = Settings.bhStyle()
        if (hole.style != style) {
            hole.style = style
            hole.setSkin(loadHoleSkin(context, style), 3.4f)
        }
        hole.ringSpin = style == "cosmic"
        hole.cVoid = Settings.bhColor(Palette.Slot.VOID)
        hole.cRing = Settings.bhColor(Palette.Slot.RING)
        hole.cIn = Settings.bhColor(Palette.Slot.DISK_IN)
        hole.cOut = Settings.bhColor(Palette.Slot.DISK_OUT)
        hole.cGlow = Settings.bhColor(Palette.Slot.GLOW)
        lensMode = Settings.bhLensMode()
        lensScale = Settings.bhLensScale()
        lensStrength = Settings.bhLensStrength()
        hole.setRadius(radius)
        hole.radiusMax = radius
        hole.alwaysVisible = true
        hole.dormant = 0f
        hole.moveTo(screenX, screenY)
        visibility = VISIBLE
        elevation = dp(48f).toFloat()
        bringToFront()
        try {
            viewTreeObserver.addOnGlobalLayoutListener(globalLayout)
        } catch (t: Throwable) {
        }
        Logs.i("HolePreview", "show screen=(${screenX.toInt()},${screenY.toInt()}) r=${radius.toInt()} target=${target.width}x${target.height}")
        val token = ++showToken
        post {
            if (token != showToken || visibility != VISIBLE) return@post
            val ol = IntArray(2)
            getLocationOnScreen(ol)
            hole.moveTo(screenX - ol[0], screenY - ol[1])
            hole.clampInto(width, height, dp(2f).toFloat())
            targetView = target
            invalidate()
        }
    }

    /** 拍整页快照（含顶栏/格式栏/底栏），隐藏实时页面；工具栏也被快照一起弯折。 */
    private fun captureRoot() {
        val root = parent as? ViewGroup ?: return
        if (root.width <= 0 || root.height <= 0) return
        try {
            val was = visibility
            visibility = INVISIBLE
            val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            try {
                root.draw(Canvas(bmp))
                // ★ ✕ 不是 root 的子 View，是预览层自己画的；先把它烘进快照，
                //   这样黑洞靠近右上角时，引力透镜也会弯折这个圆钮。
                drawClose(Canvas(bmp))
            } finally {
                visibility = was
            }
            warpBitmap?.recycle()
            warpBitmap = bmp
            meshVerts = FloatArray((meshCols + 1) * (meshRows + 1) * 2)
            targetLeft = 0f
            targetTop = 0f
            hasDrawn = false

            warpHidden.clear()
            for (i in 0 until root.childCount) {
                val c = root.getChildAt(i)
                if (c === this) continue
                if (c.visibility == View.VISIBLE) {
                    warpHidden.add(c to c.visibility)
                    c.visibility = View.INVISIBLE
                }
            }
            // 安全网：如果覆盖层这一帧没画出来，0.6s 后把实时页面放回来
            postDelayed({
                if (!hasDrawn && visibility == VISIBLE) restoreWarpHidden()
            }, 600L)
        } catch (t: Throwable) {
            Logs.e("HolePreview", t, "预览快照失败")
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

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (visibility != VISIBLE) return false
        // ✕ 是预览期间唯一“活着”的控件：整页快照把工具栏藏了，必须留这个出口
        if (e.actionMasked == MotionEvent.ACTION_DOWN && closeHit(e.x, e.y)) {
            closePressed = true
            return true
        }
        if (closePressed) {
            when (e.actionMasked) {
                MotionEvent.ACTION_MOVE -> return true
                MotionEvent.ACTION_UP -> {
                    val hit = closeHit(e.x, e.y)
                    closePressed = false
                    if (hit) onCloseRequest?.invoke()
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    closePressed = false
                    return true
                }
            }
        }
        val dx = e.x - hole.visualCx()
        val dy = e.y - hole.visualCy()
        val grab = (hole.radius * 2.4f).coerceAtLeast(dp(22f).toFloat())
        if (e.actionMasked == MotionEvent.ACTION_DOWN && dx * dx + dy * dy > grab * grab) {
            // ★ 点洞外：先把整页快照收回，恢复实时编辑器；这一下继续传给下面的 EditText，
            //   所以召唤预览后仍然可以直接长按选字/滚动，不必先关掉黑洞。
            //   洞本身留在原地，下次拖它再重新拍快照。
            if (warpBitmap != null) clearWarp()
            return false
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (dx * dx + dy * dy > grab * grab) return false
                holding = true
                dragOffX = hole.visualCx() - e.x
                dragOffY = hole.visualCy() - e.y
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!holding) return false
                // 召唤时只画洞，不弯字；第一次真正移动才开始拍快照并施力
                if (warpBitmap == null) captureRoot()
                hole.moveTo(e.x + dragOffX, e.y + dragOffY)
                hole.clampInto(width, height, dp(2f).toFloat())
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!holding) return false
                holding = false
                return true
            }
        }
        return holding
    }

    private fun closeCx(): Float = (width - dp(24f) - dp(15f)).toFloat()
    private fun closeCy(): Float = (dp(24f) + dp(15f)).toFloat()

    private fun closeHit(x: Float, y: Float): Boolean {
        if (width <= 0) return false
        val (cx, cy) = if (warpBitmap != null && meshVerts != null) {
            warpPoint(closeCx(), closeCy())
        } else {
            closeCx() to closeCy()
        }
        return abs(x - cx) <= dp(24f) && abs(y - cy) <= dp(24f)
    }

    /** 和 drawWarp 同一套透镜公式：用来算被弯折后的 ✕ 中心，保证点得到 */
    private fun warpPoint(px: Float, py: Float): Pair<Float, Float> {
        val cx = hole.visualCx()
        val cy = hole.visualCy()
        val R = (hole.radius * 2.4f * 3.15f * lensScale)
            .coerceAtLeast(150f * d)
        val dx = px - cx
        val dy = py - cy
        val r = kotlin.math.sqrt(dx * dx + dy * dy)
        if (r > R || r < 0.001f) return px to py
        val q = r / R
        val fall = 1f - q
        val strength = R * 0.30f * lensStrength.coerceIn(0f, 2f) *
            (if (lensMode == 1) -1f else 1f)
        val pull = strength * fall * fall
        val ang = kotlin.math.atan2(dy, dx) +
            (if (lensMode == 1) 0.46f else 0.34f) * lensStrength.coerceIn(0f, 2f) * fall * fall
        val rr = (r + pull).coerceIn(0.5f, R * 1.35f)
        return (cx + kotlin.math.cos(ang) * rr) to (cy + kotlin.math.sin(ang) * rr)
    }

    /** 9sp 小符号 + 48dp 判定；纸色半透明底，任何壁纸上都看得见 */
    private fun drawClose(canvas: Canvas) {
        val cx = closeCx()
        val cy = closeCy()
        val r = dp(15f).toFloat()
        closeFill.style = Paint.Style.FILL
        closeFill.color = android.graphics.Color.argb(242, 251, 248, 240)
        canvas.drawCircle(cx, cy, r, closeFill)
        closeStroke.style = Paint.Style.STROKE
        closeStroke.strokeWidth = dp(0.8f).toFloat()
        closeStroke.color = android.graphics.Color.argb(51, 141, 131, 112)
        canvas.drawCircle(cx, cy, r, closeStroke)
        closeGlyph.color = android.graphics.Color.rgb(35, 32, 26)
        closeGlyph.textAlign = Paint.Align.CENTER
        closeGlyph.textSize = 9f * resources.displayMetrics.scaledDensity
        val fm = closeGlyph.fontMetrics
        val baseline = cy - (fm.ascent + fm.descent) / 2f
        canvas.drawText("×", cx, baseline, closeGlyph)
    }

    /** 只收回快照、不收起洞：恢复实时编辑器，让选字/滚动继续可用 */
    private fun clearWarp() {
        restoreWarpHidden()
        warpBitmap?.recycle()
        warpBitmap = null
        meshVerts = null
        hasDrawn = false
        invalidate()
    }

    fun hideHole() {
        showToken++
        holding = false
        closePressed = false
        hole.alwaysVisible = false
        hole.resetAll()
        visibility = GONE
        targetView = null
        try {
            viewTreeObserver.removeOnGlobalLayoutListener(globalLayout)
        } catch (t: Throwable) {
        }
        clearWarp()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (visibility != VISIBLE) return
        hasDrawn = true
        drawWarp(canvas)
        if (hole.draw(canvas)) postInvalidateOnAnimation()
        // 快照里已经烘进 ✕；没有快照时才画实时按钮，避免叠出两个
        if (warpBitmap == null || meshVerts == null) drawClose(canvas)
    }

    private fun drawWarp(canvas: Canvas) {
        val bmp = warpBitmap ?: return
        val verts = meshVerts ?: return
        val w = bmp.width.toFloat()
        val h = bmp.height.toFloat()
        if (w <= 1f || h <= 1f) return
        val cx = hole.visualCx()
        val cy = hole.visualCy()
        // 和首页同一套引力半径：2.4（盘的跨度）× 3.15 = 7.56 × 核半径。
        // 之前这里只有 4.0×，所以预览洞大小和首页差不多、周围弯折却明显更弱。
        val R = (hole.radius * 2.4f * 3.15f * lensScale)
            .coerceAtLeast(150f * d)
        val strength = R * 0.30f * lensStrength.coerceIn(0f, 2f) *
            (if (lensMode == 1) -1f else 1f)
        val swirl = (if (lensMode == 1) 0.46f else 0.34f) *
            lensStrength.coerceIn(0f, 2f)
        var k = 0
        for (row in 0..meshRows) {
            val sy = h * row / meshRows
            for (col in 0..meshCols) {
                val sx = w * col / meshCols
                val bx = targetLeft + sx
                val by = targetTop + sy
                val dx = bx - cx
                val dy = by - cy
                val r = kotlin.math.sqrt(dx * dx + dy * dy)
                if (r > R || r < 0.001f) {
                    verts[k++] = bx
                    verts[k++] = by
                } else {
                    val q = r / R
                    val fall = 1f - q
                    val pull = strength * fall * fall
                    val ang = kotlin.math.atan2(dy, dx) + swirl * fall * fall
                    val rr = (r + pull).coerceIn(0.5f, R * 1.35f)
                    verts[k++] = cx + kotlin.math.cos(ang) * rr
                    verts[k++] = cy + kotlin.math.sin(ang) * rr
                }
            }
        }
        // 整页快照：顶栏、格式栏、底栏都在同一张图里；洞外为恒等变换
        canvas.drawBitmapMesh(bmp, meshCols, meshRows, verts, 0, null, 0, warpPaint)
    }

    override fun onDetachedFromWindow() {
        try {
            viewTreeObserver.removeOnGlobalLayoutListener(globalLayout)
        } catch (t: Throwable) {
        }
        restoreWarpHidden()
        warpBitmap?.recycle()
        warpBitmap = null
        super.onDetachedFromWindow()
    }

    private fun dp(v: Float): Int = (v * d).toInt()
}
