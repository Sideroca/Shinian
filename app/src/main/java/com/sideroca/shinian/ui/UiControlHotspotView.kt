package com.sideroca.shinian.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View

/**
 * UI 编辑器的页面实时预览：底图是当前页面真实截图，上面按真实屏幕位置画出已登记控件热点；
 * 直接点画面里的按钮即可选中要修改的控件，不需要在一长串列表里找。
 */
class UiControlHotspotView(context: Context) : View(context) {
    data class Item(val controlId: String, val label: String, val bounds: IntArray)

    private var bitmap: Bitmap? = null
    private var items: List<Item> = emptyList()
    private var selectedId: String? = null
    private var contentW = 1f
    private var contentH = 1f
    var onSelect: ((String) -> Unit)? = null

    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * resources.displayMetrics.density
        color = 0x883A7BD8.toInt()
    }
    private val selPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * resources.displayMetrics.density
        color = 0xFFD53A3A.toInt()
    }
    private val labelBg = Paint().apply { color = 0xCC1A1A1A.toInt() }
    private val labelText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 10f * resources.displayMetrics.density
    }
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    /** pageW/pageH 是记录控件 bounds 时的页面根尺寸（真实 px）；截图可能缩放，热点按这个比例映射。 */
    fun setData(bmp: Bitmap?, list: List<Item>, selected: String?, pageW: Int = 0, pageH: Int = 0) {
        bitmap = bmp
        items = list
        selectedId = selected
        if (pageW > 0 && pageH > 0) {
            contentW = pageW.toFloat()
            contentH = pageH.toFloat()
        } else if (bmp != null) {
            contentW = bmp.width.toFloat().coerceAtLeast(1f)
            contentH = bmp.height.toFloat().coerceAtLeast(1f)
        } else {
            var maxX = 1f; var maxY = 1f
            for (i in list) if (i.bounds.size >= 4) {
                maxX = maxOf(maxX, (i.bounds[0] + i.bounds[2]).toFloat())
                maxY = maxOf(maxY, (i.bounds[1] + i.bounds[3]).toFloat())
            }
            contentW = maxX
            contentH = maxY
        }
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val ratio = if (contentH > 0) contentW / contentH else 1f
        // 长设置页允许更高的预览；用户可用编辑器整体滚动查看热点
        val h = (w / ratio.coerceIn(0.3f, 2.6f)).toInt().coerceAtMost((520f * resources.displayMetrics.density).toInt())
        setMeasuredDimension(w, h.coerceAtLeast((150f * resources.displayMetrics.density).toInt()))
    }

    private fun imageRect(): RectF {
        // 底图和坐标共用页面本地宽高；截图按页面比例铺到 stage 内
        val bw = contentW.coerceAtLeast(1f)
        val bh = contentH.coerceAtLeast(1f)
        val k = minOf(width / bw, height / bh)
        val dw = bw * k
        val dh = bh * k
        val l = (width - dw) / 2f
        val t = (height - dh) / 2f
        return RectF(l, t, l + dw, t + dh)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(0xFF222222.toInt())
        val stage = imageRect()
        val bmp = bitmap
        if (bmp != null) {
            canvas.drawBitmap(bmp, null, stage, bmpPaint)
        }
        val scaleX = stage.width() / contentW
        val scaleY = stage.height() / contentH
        for (it in items) {
            if (it.bounds.size < 4) continue
            val r = RectF(
                stage.left + it.bounds[0] * scaleX,
                stage.top + it.bounds[1] * scaleY,
                stage.left + (it.bounds[0] + it.bounds[2]) * scaleX,
                stage.top + (it.bounds[1] + it.bounds[3]) * scaleY
            )
            canvas.drawRect(r, if (it.controlId == selectedId) selPaint else boxPaint)
            val label = it.label.take(12)
            if (label.isNotEmpty()) {
                val tw = labelText.measureText(label)
                val lh = labelText.textSize + 4f
                val lx = r.left.coerceIn(stage.left, (stage.right - tw - 6f).coerceAtLeast(stage.left))
                val ly = if (r.top - lh - 6f >= stage.top) (r.top - lh - 4f) else (r.top + 2f).coerceAtMost(stage.bottom - lh)
                canvas.drawRect(lx, ly, lx + tw + 6f, ly + lh, labelBg)
                canvas.drawText(label, lx + 3f, ly + lh - 3f, labelText)
            }
        }
        if (bmp == null) {
            labelText.textSize = 14f * resources.displayMetrics.density
            // 没截到图时也能看到热点（按记录的位置框）
            val c = "当前页面还没有预览截图，进入页面再回来即可看到真实界面"
            canvas.drawText(c, 12f, height / 2f, labelText)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_DOWN) return false
        val stage = imageRect()
        if (!stage.contains(event.x, event.y)) return false
        val kw = contentW.coerceAtLeast(1f)
        val kh = contentH.coerceAtLeast(1f)
        val cx = (event.x - stage.left) * kw / stage.width().coerceAtLeast(1f)
        val cy = (event.y - stage.top) * kh / stage.height().coerceAtLeast(1f)
        for (it in items.asReversed()) {
            if (it.bounds.size < 4) continue
            if (cx >= it.bounds[0] && cx <= it.bounds[0] + it.bounds[2] &&
                cy >= it.bounds[1] && cy <= it.bounds[1] + it.bounds[3]
            ) {
                selectedId = it.controlId
                invalidate()
                onSelect?.invoke(it.controlId)
                return true
            }
        }
        return true
    }
}
