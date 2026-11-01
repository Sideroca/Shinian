package com.sideroca.shinian

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

/**
 * 笔记编辑器里的「黑洞预览」覆盖层。
 *
 * 拖动时不再只靠 RenderEffect：会把编辑器正文拍成一张快照，隐藏实时正文，
 * 再用 Canvas.drawBitmapMesh 对快照做径向拉伸 + 旋涡；黑洞叠在同一坐标系上。
 * 这样预览和首页一样，移动洞时周围文字会真的被弯折，而不是像贴纸。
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
    private var targetView: View? = null
    private var targetLeft = 0f
    private var targetTop = 0f

    private var warpBitmap: Bitmap? = null
    private var meshVerts: FloatArray? = null
    private val warpPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val meshCols = 40
    private val meshRows = 56

    init {
        // 洞本身可拖；点在洞外返回 false，让编辑器照常收到触摸
        isClickable = true
        isFocusable = false
        visibility = GONE
        setWillNotDraw(false)
    }

    /**
     * @param screenX/screenY 洞中心的屏幕坐标
     * @param radius 核半径（px）
     * @param target 要弯折的内容 View（编辑器正文）
     */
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
        // 先用屏幕坐标占位，避免第一帧闪在左上角；post 里再按真实局部坐标夹紧
        hole.moveTo(screenX, screenY)
        visibility = VISIBLE
        elevation = dp(48f).toFloat()
        bringToFront()
        Logs.i("HolePreview", "show screen=(${screenX.toInt()},${screenY.toInt()}) r=${radius.toInt()} target=${target.width}x${target.height}")
        val token = ++showToken
        // 等这一帧布局完成后再换算坐标（GONE → VISIBLE 时 getLocationOnScreen 才可靠）
        post {
            if (token != showToken || visibility != VISIBLE) return@post
            val ol = IntArray(2)
            val tl = IntArray(2)
            getLocationOnScreen(ol)
            target.getLocationOnScreen(tl)
            val lx = screenX - ol[0]
            val ly = screenY - ol[1]
            hole.moveTo(lx, ly)
            // 小洞也要保证整颗（含盘）在屏幕内，不被裁
            hole.clampInto(width, height, dp(2f).toFloat())
            captureTarget(target, ol, tl)
            invalidate()
        }
    }

    /** 拍一张未弯的编辑器快照；隐藏实时正文，避免“分身” */
    private fun captureTarget(target: View, ol: IntArray, tl: IntArray) {
        if (target.width <= 0 || target.height <= 0) return
        try {
            val bmp = Bitmap.createBitmap(target.width, target.height, Bitmap.Config.ARGB_8888)
            try {
                target.setRenderEffect(null)
            } catch (t: Throwable) {
            }
            target.draw(Canvas(bmp))
            warpBitmap?.recycle()
            warpBitmap = bmp
            meshVerts = FloatArray((meshCols + 1) * (meshRows + 1) * 2)
            targetLeft = (tl[0] - ol[0]).toFloat()
            targetTop = (tl[1] - ol[1]).toFloat()
            targetView = target
            target.alpha = 0f
            target.invalidate()
        } catch (t: Throwable) {
            Logs.e("HolePreview", t, "预览快照失败")
            warpBitmap = null
            meshVerts = null
        }
    }

    /** 预览洞可拖动；网格快照跟着洞实时弯折 */
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (visibility != VISIBLE) return false
        val dx = e.x - hole.cx
        val dy = e.y - hole.cy
        val grab = (hole.radius * 2.4f).coerceAtLeast(dp(22f).toFloat())
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (dx * dx + dy * dy > grab * grab) return false
                holding = true
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!holding) return false
                hole.moveTo(e.x, e.y)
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
        targetView?.alpha = 1f
        targetView?.invalidate()
        targetView = null
        warpBitmap?.recycle()
        warpBitmap = null
        meshVerts = null
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (visibility != VISIBLE) return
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
        val R = (hole.radius * hole.diskOuter * 3.2f)
            .coerceAtLeast(130f * d)
        val strength = R * 0.30f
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
        canvas.drawBitmapMesh(bmp, meshCols, meshRows, verts, 0, null, 0, warpPaint)
    }

    override fun onDetachedFromWindow() {
        targetView?.alpha = 1f
        targetView = null
        warpBitmap?.recycle()
        warpBitmap = null
        super.onDetachedFromWindow()
    }

    private fun dp(v: Float): Int = (v * d).toInt()
}
