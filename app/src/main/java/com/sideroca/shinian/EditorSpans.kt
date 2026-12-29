package com.sideroca.shinian

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.view.MotionEvent
import android.view.ViewConfiguration

/**
 * 格式栏容器（新编辑器底部工具条仍在使用）：
 * 在子按钮收到 ACTION_DOWN 前回调；按住后上/下滑可拉起/收起抽屉。
 */
class FormatRow @JvmOverloads constructor(
    context: Context,
    attrs: android.util.AttributeSet? = null
) : android.widget.LinearLayout(context, attrs) {
    var onAnyDown: (() -> Unit)? = null
    var onPullUp: (() -> Unit)? = null
    var onPullDown: (() -> Unit)? = null

    private val pullHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val pullSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private var pullDownX = 0f
    private var pullDownY = 0f
    private var pullArmed = false
    private var pullConsumed = false
    private var pullArmRunnable: Runnable? = null

    private fun cancelPullArm() {
        pullArmRunnable?.let { pullHandler.removeCallbacks(it) }
        pullArmRunnable = null
        pullArmed = false
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            onAnyDown?.invoke()
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pullDownX = ev.rawX
                pullDownY = ev.rawY
                pullConsumed = false
                cancelPullArm()
                pullArmed = true
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                if (pullConsumed) return true
                val dx = kotlin.math.abs(ev.rawX - pullDownX)
                val up = pullDownY - ev.rawY
                val threshold = 20f * resources.displayMetrics.density
                if (pullArmed) {
                    if (up > threshold && up > dx * 1.2f && onPullUp != null) {
                        pullConsumed = true
                        pullArmed = false
                        onPullUp?.invoke()
                        return true
                    }
                    if (-up > threshold && -up > dx * 1.2f && onPullDown != null) {
                        pullConsumed = true
                        pullArmed = false
                        onPullDown?.invoke()
                        return true
                    }
                    if (dx > threshold && dx > kotlin.math.abs(up) * 1.2f) pullArmed = false
                }
                return false
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                val consumed = pullConsumed
                pullConsumed = false
                cancelPullArm()
                if (consumed) return true
            }
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                val consumed = pullConsumed
                pullConsumed = false
                cancelPullArm()
                if (consumed) return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (pullConsumed) return true
            }
        }
        return super.onTouchEvent(ev)
    }
}

/** 旧 RichText 解析/纸底绘制仍会用到的几个轻量标记 Span（不再带旧编辑器绘制逻辑）。 */
class TextColorSpan(val color: Int) : CharacterStyle() {
    override fun updateDrawState(tp: TextPaint) { tp.color = color }
}

class QuoteTextSpan : CharacterStyle() {
    override fun updateDrawState(tp: TextPaint) {
        val base = RichText.QUOTE_TEXT
        val a = ((base ushr 24) and 0xFF) * Settings.quoteTextAlphaPct() / 100
        tp.color = (base and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)
    }
}

class PaperBackdropSpan(val color: Int, val heightPct: Int) : CharacterStyle() {
    override fun updateDrawState(tp: TextPaint) {}
}

class PaperAutoExcludeSpan : CharacterStyle() {
    override fun updateDrawState(tp: TextPaint) {}
}
