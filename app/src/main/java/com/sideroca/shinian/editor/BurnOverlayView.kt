package com.sideroca.shinian.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.TextView
import com.sideroca.shinian.BurnFx

/**
 * 删除燃烧覆盖层：复用旧 BurnFx（支持经典/冷焰/赤焰/自定义导入贴图 BurnEffect.loadBitmap）。
 * 传入已捕获的屏幕位图与要烧掉的矩形（outerRoot 坐标），从下往上烧；结束后移除覆盖层。
 */
class BurnOverlayView(context: Context) : View(context) {
    var onFinished: (() -> Unit)? = null
    private val host = TextView(context)
    private val fx = BurnFx(host)
    private var active = false

    init {
        setWillNotDraw(false)
        isClickable = false
    }

    fun start(bitmap: Bitmap?, left: Float, top: Float, right: Float, bottom: Float, durationMs: Long = -1L) {
        if (bitmap == null || right <= left || bottom <= top) {
            try { bitmap?.recycle() } catch (_: Throwable) {}
            post { onFinished?.invoke() }
            return
        }
        fx.fireRect(bitmap, left, top, right, bottom, durationMs)
        active = true
        invalidate()
    }

    /** 删字即焚：不截屏，直接按字符位置叠文字粒子。 */
    fun startTextBurn(snippet: String, items: List<BurnFx.GlyphPos>) {
        if (snippet.isEmpty() || items.isEmpty()) {
            post { onFinished?.invoke() }
            return
        }
        fx.fireAt(snippet, items)
        active = true
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!active) return
        val more = try { fx.draw(canvas) } catch (_: Throwable) { false }
        if (more) {
            postInvalidateOnAnimation()
        } else {
            active = false
            // 不能在自身 onDraw 里直接让父 View 移除自己（父级正在遍历子视图绘制），
            // 否则 FrameLayout dispatchDraw 遍历到空引用会抛 IllegalStateException。
            post { onFinished?.invoke() }
        }
    }
}
