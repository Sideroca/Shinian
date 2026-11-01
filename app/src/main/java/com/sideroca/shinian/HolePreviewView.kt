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
        setSkin(loadHoleSkin(context))
        diskOuter = 2.4f
        drift = false
        dormant = 0f
        alwaysVisible = false
        ringSpin = true
    }

    private val d = resources.displayMetrics.density
    private var showToken = 0
    private var holding = false
    private var dragOffX = 0f
    private var dragOffY = 0f
    private var targetView: View? = null
    private var targetLeft = 0f
    private var targetTop = 0f

    private var warpBitmap: Bitmap? = null
    private var meshVerts: FloatArray? = null
    private val warpPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val meshCols = 40
    private val meshRows = 56
    private val warpHidden = ArrayList<Pair<View, Int>>()
    private var hasDrawn = false
    private var recapturing = false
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
        hole.cVoid = Settings.bhColor(Palette.Slot.VOID)
        hole.cRing = Settings.bhColor(Palette.Slot.RING)
        hole.cIn = Settings.bhColor(Palette.Slot.DISK_IN)
        hole.cOut = Settings.bhColor(Palette.Slot.DISK_OUT)
        hole.cGlow = Settings.bhColor(Palette.Slot.GLOW)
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
        val dx = e.x - hole.cx
        val dy = e.y - hole.cy
        val grab = (hole.radius * 2.4f).coerceAtLeast(dp(22f).toFloat())
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (dx * dx + dy * dy > grab * grab) return false
                holding = true
                dragOffX = hole.cx - e.x
                dragOffY = hole.cy - e.y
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

    fun hideHole() {
        showToken++
        holding = false
        hole.alwaysVisible = false
        hole.resetAll()
        visibility = GONE
        targetView = null
        try {
            viewTreeObserver.removeOnGlobalLayoutListener(globalLayout)
        } catch (t: Throwable) {
        }
        restoreWarpHidden()
        warpBitmap?.recycle()
        warpBitmap = null
        meshVerts = null
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (visibility != VISIBLE) return
        hasDrawn = true
        drawWarp(canvas)
        if (hole.draw(canvas)) postInvalidateOnAnimation()
    }

    private fun drawWarp(canvas: Canvas) {
        val bmp = warpBitmap ?: return
        val verts = meshVerts ?: return
        val w = bmp.width.toFloat()
        val h = bmp.height.toFloat()
        if (w <= 1f || h <= 1f) return
        val cx = hole.visualCx()
        val cy = hole.visualCy()
        val R = (hole.radius * 3.15f)
            .coerceAtLeast(100f * d)
        val strength = R * 0.28f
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
                    val ang = kotlin.math.atan2(dy, dx) + 0.34f * fall * fall
                    val rr = r + pull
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
