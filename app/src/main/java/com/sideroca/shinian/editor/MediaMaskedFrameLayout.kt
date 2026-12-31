package com.sideroca.shinian.editor

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.widget.FrameLayout
import com.sideroca.shinian.core.model.MediaGeometry
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.MediaPoint

/**
 * 支持任意（含凹多边形/洞）轮廓裁切的媒体覆盖层容器。
 * - 只负责画面裁剪，不消费触摸：空角/凹口触摸继续穿透到下层编辑器；
 * - 使用与静态渲染/排版/命中同一份 MediaGeometry.footprintOf 归一化 rings。
 */
class MediaMaskedFrameLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    private var maskPlacement: MediaPlacement? = null

    init {
        isClickable = false
        isFocusable = false
        isFocusableInTouchMode = false
        isLongClickable = false
    }

    fun setMaskPlacement(pl: MediaPlacement?) {
        maskPlacement = pl
        invalidate()
    }

    override fun dispatchDraw(canvas: Canvas) {
        val pl = maskPlacement
        if (pl == null || width <= 0 || height <= 0) {
            super.dispatchDraw(canvas)
            return
        }
        val fp = MediaGeometry.footprintOf(pl)
        val save = canvas.save()
        val path = android.graphics.Path().apply {
            fillType = android.graphics.Path.FillType.EVEN_ODD
            for (ring in fp.rings) {
                val pts = ring.points
                if (pts.size < 3) continue
                for ((i, p) in pts.withIndex()) {
                    val x = mapX(p) * width
                    val y = p.y.coerceIn(0f, 1f) * height
                    if (i == 0) moveTo(x, y) else lineTo(x, y)
                }
                close()
            }
        }
        canvas.clipPath(path)
        super.dispatchDraw(canvas)
        canvas.restoreToCount(save)
    }

    private fun mapX(p: MediaPoint): Float {
        // 归一化轮廓始终相对显示框宽度；保留接口避免未来 crop 扩展时改布局。
        return p.x.coerceIn(0f, 1f)
    }

    // 不消费触摸：返回 false，让事件落到下层 ShinianEditorView；命中由 core footprint 决定。
    override fun onTouchEvent(event: android.view.MotionEvent): Boolean = false
}
