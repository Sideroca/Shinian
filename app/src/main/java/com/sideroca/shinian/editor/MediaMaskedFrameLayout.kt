package com.sideroca.shinian.editor

import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import android.util.AttributeSet
import android.widget.FrameLayout
import com.sideroca.shinian.core.model.MediaPlacement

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
        // 与静态渲染/命中/快照同一份 MediaFootprint 归一化 rings，路径构造复用 MediaShapeRender。
        val path = MediaShapeRender.footprintLocalPath(pl, RectF(0f, 0f, width.toFloat(), height.toFloat()))
        if (path.isEmpty) {
            super.dispatchDraw(canvas)
            return
        }
        val save = canvas.save()
        canvas.clipPath(path)
        super.dispatchDraw(canvas)
        canvas.restoreToCount(save)
    }

    // 不消费触摸：返回 false，让事件落到下层 ShinianEditorView；命中由 core footprint 决定。
    override fun onTouchEvent(event: android.view.MotionEvent): Boolean = false
}
