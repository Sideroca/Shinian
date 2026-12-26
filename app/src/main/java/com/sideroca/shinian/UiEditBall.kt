package com.sideroca.shinian

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * 自定义模式入口/工具球（不依赖系统悬浮窗权限）：
 *  - 普通页面上点击进入自定义模式；模式内点击收起/展开顶部提示与底部工具条；
 *  - 可拖到任意边缘（位置按屏幕比例保存）；长按可隐藏入口球；
 *  - 外观是带「自定」文字的普通圆形按钮，不再是第二个狙击镜。
 */
class UiEditBall(context: Context) : View(context) {
    var onTap: (() -> Unit)? = null
    var onLongClick: (() -> Unit)? = null

    private val density = context.resources.displayMetrics.density
    private fun dp(v: Float): Int = (v * density).toInt()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val prefs = context.getSharedPreferences("ui_edit_ball", Context.MODE_PRIVATE)

    private val cCard = Themes.color(context, R.attr.cCard)
    private val cAcc = Themes.color(context, R.attr.cAccent)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = (cCard and 0x00FFFFFF) or (0xD8 shl 24)
    }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = (cAcc and 0x00FFFFFF) or (0xCC shl 24)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = cAcc
        textAlign = Paint.Align.CENTER
        textSize = 10.5f * density
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        isFakeBoldText = true
    }

    private var downRawX = 0f
    private var downRawY = 0f
    private var startTx = 0f
    private var startTy = 0f
    private var dragging = false
    private var downTime = 0L

    init {
        isClickable = true
        isFocusable = true
        elevation = 5f * density
    }

    fun restorePosition() {
        val p = parent as? ViewGroup ?: return
        if (p.width <= 0 || p.height <= 0) return
        val bottomInset = ViewCompat.getRootWindowInsets(this)
            ?.getInsets(WindowInsetsCompat.Type.systemBars())?.bottom ?: 0
        val maxX = (p.width - width).coerceAtLeast(0)
        val maxY = (p.height - height - bottomInset - dp(6f)).coerceAtLeast(0)
        val fx = prefs.getFloat("fx", -1f)
        val fy = prefs.getFloat("fy", -1f)
        val x = if (fx >= 0f) (fx * maxX).toInt() else maxX
        val y = if (fy >= 0f) (fy * maxY).toInt() else (p.height * 0.56f).toInt().coerceIn(0, maxY)
        val lp = layoutParams as? FrameLayout.LayoutParams ?: return
        lp.gravity = Gravity.TOP or Gravity.START
        lp.leftMargin = x
        lp.topMargin = y
        layoutParams = lp
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f
        val r = minOf(w, h) / 2f - 1.5f * density
        canvas.drawCircle(cx, cy, r, fill)
        ring.strokeWidth = 1.4f * density
        canvas.drawCircle(cx, cy, r, ring)
        val fm = labelPaint.fontMetrics
        val baseline = cy - (fm.ascent + fm.descent) / 2f
        canvas.drawText("自定", cx, baseline, labelPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                startTx = translationX
                startTy = translationY
                dragging = false
                downTime = System.currentTimeMillis()
                isPressed = true
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                if (!dragging && (kotlin.math.abs(dx) > slop || kotlin.math.abs(dy) > slop)) {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (dragging) {
                    translationX = startTx + dx
                    translationY = startTy + dy
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                isPressed = false
                val p = parent as? ViewGroup
                if (dragging && p != null) {
                    val lp = (layoutParams as? FrameLayout.LayoutParams) ?: return true
                    val bottomInset = ViewCompat.getRootWindowInsets(this)
                        ?.getInsets(WindowInsetsCompat.Type.systemBars())?.bottom ?: 0
                    val maxX = (p.width - width).coerceAtLeast(0)
                    val maxY = (p.height - height - bottomInset - dp(6f)).coerceAtLeast(0)
                    val nx = (lp.leftMargin + translationX).toInt().coerceIn(0, maxX)
                    val ny = (lp.topMargin + translationY).toInt().coerceIn(0, maxY)
                    lp.leftMargin = nx
                    lp.topMargin = ny
                    translationX = 0f
                    translationY = 0f
                    layoutParams = lp
                    prefs.edit()
                        .putFloat("fx", if (maxX > 0) nx.toFloat() / maxX else 0f)
                        .putFloat("fy", if (maxY > 0) ny.toFloat() / maxY else 0f)
                        .apply()
                } else if (!dragging) {
                    val held = System.currentTimeMillis() - downTime
                    if (held >= 500) {
                        performLongClick()
                        onLongClick?.invoke()
                    } else if (held < 600) {
                        performClick()
                        onTap?.invoke()
                    }
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                isPressed = false
                if (dragging) {
                    translationX = 0f
                    translationY = 0f
                }
                dragging = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
