package com.sideroca.shinian

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.View

/**
 * 笔记编辑器里的「黑洞预览」覆盖层。
 *
 * 关键：**黑洞本体和文字透镜分开**。
 *  - 本 View 只画洞（在 EditText 之上）；
 *  - 文字弯折由 [GravityLens] 作用在下面的 EditText 上；
 * 所以洞本身不会被自己的透镜弯成奇怪的样子，也不会被编辑器裁掉。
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
    }

    private val lens = GravityLens()
    private val d = resources.displayMetrics.density
    private var showToken = 0

    init {
        isClickable = false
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
            val cx = (ol[0] + hole.cx) - tl[0]
            val cy = (ol[1] + hole.cy) - tl[1]
            val lensR = (radius * 6.2f).coerceAtLeast(dp(96f).toFloat())
            lens.attach(target)
            lens.update(cx, cy, lensR, strength = 0.50f, swirl = 0.20f)
            invalidate()
        }
    }

    fun hideHole() {
        showToken++
        hole.alwaysVisible = false
        hole.resetAll()
        visibility = GONE
        lens.detach()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (visibility != VISIBLE) return
        if (hole.draw(canvas)) postInvalidateOnAnimation()
    }

    override fun onDetachedFromWindow() {
        lens.detach()
        super.onDetachedFromWindow()
    }

    private fun dp(v: Float): Int = (v * d).toInt()
}
