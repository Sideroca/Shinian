package com.sideroca.shinian.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.sideroca.shinian.core.model.MediaPolygonGeometry
import com.sideroca.shinian.core.model.MediaPolygonPoint
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * 自定义多边形点编辑器（媒体卡片第 2 页用）：
 * - 初始四点 = 显示框四角矩形（归一化坐标）；
 * - 拖顶点改形（夹在 0..1，支持凹多边形）；拖到另一个顶点附近自动吸附合并（4→3 三角形）；
 * - 点边可在该边插入新点并继续拖；至少 3 点；
 * - 卡片按钮可删选中点 / 最长边加点 / 恢复四点矩形；
 * - 内部实时用同一份多边形裁切预览图（无图时画半透明占位）；页面画布同步实时预览。
 * 注意：只改变显示形状；排版/命中/选择仍按矩形占位框。
 */
class MediaPolygonEditorView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val paddingPx = 16f * density
    private val handleRadiusPx = 7.5f * density
    private val handleHitPx = 24f * density
    private val edgeHitPx = 18f * density
    private val snapPx = 16f * density

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.argb(22, 0, 0, 0) }
    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.argb(14, 0, 0, 0) }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = Color.argb(80, 0, 0, 0)
    }
    private val shapePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        color = 0xFF2B6FD6.toInt()
        strokeJoin = Paint.Join.ROUND
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }
    private val handleStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        color = 0xFF2B6FD6.toInt()
    }
    private val selectedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFF2B6FD6.toInt()
    }
    private val midDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(100, 43, 111, 214)
    }
    private val snapPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        color = 0xFFD65A31.toInt()
    }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val path = Path()

    var points: List<MediaPolygonPoint> = MediaPolygonGeometry.defaultRect()
        private set
    var previewBitmap: Bitmap? = null
        set(value) {
            field = value
            invalidate()
        }
    var aspectRatio: Float = 4f / 3f
        set(value) {
            field = value.coerceIn(0.25f, 4f)
            invalidate()
        }
    var onPolygonChanged: ((List<MediaPolygonPoint>) -> Unit)? = null
    var onSelectionChanged: ((Int) -> Unit)? = null

    var selectedIndex: Int = -1
        private set
    private var activeDragIndex = -1
    private var downX = 0f
    private var downY = 0f

    fun setPoints(newPoints: List<MediaPolygonPoint>) {
        points = if (MediaPolygonGeometry.isValid(newPoints)) newPoints.map { MediaPolygonGeometry.clamp(it) }
        else MediaPolygonGeometry.defaultRect()
        selectedIndex = -1
        activeDragIndex = -1
        onSelectionChanged?.invoke(-1)
        invalidate()
    }

    fun canDeleteSelected(): Boolean = points.size > 3 && selectedIndex in points.indices

    fun deleteSelectedPoint(): Boolean {
        if (!canDeleteSelected()) return false
        points = MediaPolygonGeometry.deletePoint(points, selectedIndex)
        selectedIndex = -1
        activeDragIndex = -1
        onSelectionChanged?.invoke(-1)
        notifyChanged()
        return true
    }

    fun insertPointOnLongestEdge(): Boolean {
        val edge = MediaPolygonGeometry.longestEdgeIndex(points)
        if (edge < 0) return false
        points = MediaPolygonGeometry.insertPointOnEdge(points, edge, 0.5f)
        selectedIndex = (edge + 1).coerceIn(0, points.size - 1)
        activeDragIndex = selectedIndex
        onSelectionChanged?.invoke(selectedIndex)
        notifyChanged()
        return true
    }

    fun restoreRect() {
        points = MediaPolygonGeometry.restoreRect()
        selectedIndex = -1
        activeDragIndex = -1
        onSelectionChanged?.invoke(-1)
        notifyChanged()
    }

    private fun notifyChanged() {
        invalidate()
        onPolygonChanged?.invoke(points)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val wMode = MeasureSpec.getMode(widthMeasureSpec)
        val w = if (wMode == MeasureSpec.UNSPECIFIED) (260f * density).toInt() else MeasureSpec.getSize(widthMeasureSpec)
        val desiredH = (220f * density).toInt()
        setMeasuredDimension(w, resolveSize(desiredH, heightMeasureSpec))
    }

    private fun editorBox(): RectF {
        val availW = (width - paddingPx * 2f).coerceAtLeast(1f)
        val availH = (height - paddingPx * 2f).coerceAtLeast(1f)
        val aspect = aspectRatio.coerceIn(0.25f, 4f)
        var w = availW
        var h = w / aspect
        if (h > availH) {
            h = availH
            w = h * aspect
        }
        val left = (width - w) / 2f
        val top = (height - h) / 2f
        return RectF(left, top, left + w, top + h)
    }

    private fun toPixel(p: MediaPolygonPoint, box: RectF): MediaPolygonPoint =
        MediaPolygonPoint(box.left + p.x * box.width(), box.top + p.y * box.height())

    private fun fromPixel(x: Float, y: Float, box: RectF): MediaPolygonPoint =
        MediaPolygonPoint(
            ((x - box.left) / box.width().coerceAtLeast(1f)).coerceIn(0f, 1f),
            ((y - box.top) / box.height().coerceAtLeast(1f)).coerceIn(0f, 1f)
        )

    private fun buildPath(box: RectF): Path {
        path.reset()
        if (points.isEmpty()) return path
        for (i in points.indices) {
            val p = toPixel(points[i], box)
            if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
        }
        path.close()
        return path
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val box = editorBox()
        canvas.drawRoundRect(box, 8f * density, 8f * density, boxPaint)
        val p = buildPath(box)
        val bmp = previewBitmap
        if (bmp != null && !bmp.isRecycled && bmp.width > 0 && bmp.height > 0) {
            canvas.save()
            canvas.clipPath(p)
            drawBitmapCenterCrop(canvas, bmp, box)
            canvas.restore()
        } else {
            canvas.drawPath(p, fillPaint)
        }
        canvas.drawPath(p, shapePaint)
        canvas.drawRoundRect(box, 8f * density, 8f * density, borderPaint)

        // 边中点小圆点：点边即可加点。
        if (points.size >= 3) {
            for (i in points.indices) {
                val a = toPixel(points[i], box)
                val b = toPixel(points[(i + 1) % points.size], box)
                canvas.drawCircle((a.x + b.x) / 2f, (a.y + b.y) / 2f, 2.4f * density, midDotPaint)
            }
        }

        // 拖动时接近另一顶点的吸附目标圈。
        if (activeDragIndex in points.indices) {
            val normNow = points[activeDragIndex]
            val snapNorm = snapNorm(box)
            var target: MediaPolygonPoint? = null
            var best = snapNorm + 1e-6f
            for (i in points.indices) {
                if (i == activeDragIndex) continue
                val d = MediaPolygonGeometry.distance(normNow, points[i])
                if (d <= best) {
                    best = d
                    target = points[i]
                }
            }
            if (target != null) {
                val tp = toPixel(target, box)
                canvas.drawCircle(tp.x, tp.y, handleRadiusPx * 1.7f, snapPaint)
            }
        }

        for (i in points.indices) {
            val hp = toPixel(points[i], box)
            val selected = i == selectedIndex
            val r = if (selected) handleRadiusPx + 1.5f * density else handleRadiusPx
            canvas.drawCircle(hp.x, hp.y, r, if (selected) selectedPaint else handlePaint)
            canvas.drawCircle(hp.x, hp.y, r, handleStrokePaint)
        }
    }

    private fun drawBitmapCenterCrop(canvas: Canvas, bmp: Bitmap, dst: RectF) {
        val bw = bmp.width.toFloat()
        val bh = bmp.height.toFloat()
        if (bw <= 0f || bh <= 0f || dst.width() <= 0f || dst.height() <= 0f) return
        val scale = max(dst.width() / bw, dst.height() / bh)
        val srcW = dst.width() / scale
        val srcH = dst.height() / scale
        val left = (bw - srcW) / 2f
        val top = (bh - srcH) / 2f
        val src = Rect(
            left.toInt(), top.toInt(),
            (left + srcW).toInt().coerceAtMost(bmp.width),
            (top + srcH).toInt().coerceAtMost(bmp.height)
        )
        canvas.drawBitmap(bmp, src, dst, bitmapPaint)
    }

    private fun snapNorm(box: RectF): Float =
        (snapPx / max(1f, min(box.width(), box.height()))).coerceIn(0.02f, 0.25f)

    private fun vertexAt(x: Float, y: Float, box: RectF): Int {
        var best = -1
        var bestD = handleHitPx
        for (i in points.indices) {
            val p = toPixel(points[i], box)
            val d = hypot((x - p.x).toDouble(), (y - p.y).toDouble()).toFloat()
            if (d <= bestD) {
                bestD = d
                best = i
            }
        }
        return best
    }

    private fun edgeAt(x: Float, y: Float, box: RectF): Pair<Int, Float>? {
        if (points.size < 3) return null
        var bestEdge = -1
        var bestT = 0f
        var bestD = edgeHitPx
        for (i in points.indices) {
            val a = toPixel(points[i], box)
            val b = toPixel(points[(i + 1) % points.size], box)
            val dx = b.x - a.x
            val dy = b.y - a.y
            val len2 = dx * dx + dy * dy
            val t = if (len2 <= 1e-6f) 0f else (((x - a.x) * dx + (y - a.y) * dy) / len2).coerceIn(0f, 1f)
            val px = a.x + dx * t
            val py = a.y + dy * t
            val d = hypot((x - px).toDouble(), (y - py).toDouble()).toFloat()
            if (d <= bestD) {
                bestD = d
                bestEdge = i
                bestT = t
            }
        }
        return if (bestEdge >= 0) bestEdge to bestT else null
    }

    private fun setSelected(index: Int) {
        if (selectedIndex == index) return
        selectedIndex = index
        onSelectionChanged?.invoke(index)
        invalidate()
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val box = editorBox()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                val v = vertexAt(event.x, event.y, box)
                if (v >= 0) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    activeDragIndex = v
                    setSelected(v)
                    return true
                }
                val edge = edgeAt(event.x, event.y, box)
                if (edge != null) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    points = MediaPolygonGeometry.insertPointOnEdge(points, edge.first, edge.second)
                    activeDragIndex = (edge.first + 1).coerceIn(0, points.size - 1)
                    setSelected(activeDragIndex)
                    notifyChanged()
                    return true
                }
                activeDragIndex = -1
                setSelected(-1)
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                if (activeDragIndex in points.indices) {
                    val norm = fromPixel(event.x, event.y, box)
                    val result = MediaPolygonGeometry.movePoint(
                        points = points,
                        index = activeDragIndex,
                        newPoint = norm,
                        snapRadius = snapNorm(box)
                    )
                    if (result.merged) {
                        points = result.points
                        activeDragIndex = -1
                        selectedIndex = -1
                        onSelectionChanged?.invoke(-1)
                        notifyChanged()
                    } else {
                        points = result.points
                        activeDragIndex = result.draggedIndex
                        if (selectedIndex != activeDragIndex) {
                            selectedIndex = activeDragIndex
                            onSelectionChanged?.invoke(activeDragIndex)
                        }
                        notifyChanged()
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (activeDragIndex < 0 && hypot((event.x - downX).toDouble(), (event.y - downY).toDouble()) <= touchSlop) {
                    performClick()
                }
                activeDragIndex = -1
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                activeDragIndex = -1
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
