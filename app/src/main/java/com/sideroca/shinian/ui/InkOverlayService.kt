package com.sideroca.shinian.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import com.sideroca.shinian.core.scene3d.SceneDirtyRect
import com.sideroca.shinian.core.scene3d.SceneInkOverlaySpec
import com.sideroca.shinian.core.scene3d.SceneInkPoint
import com.sideroca.shinian.core.scene3d.SceneInkStroke
import com.sideroca.shinian.core.scene3d.SceneTextureTransformSpec
import kotlin.math.max

/**
 * 封面/卡片写画的即时光栅服务（服务层草稿，不改任何页面）：
 * 维护一张透明 overlay bitmap，begin/add/endStrokes 增量绘制并返回脏区；
 * GL/2D 渲染层可只上传 dirtyRect 对应区域；核心数据用 SceneInkOverlaySpec。
 */
class InkOverlayService(
    private val widthPx: Int,
    private val heightPx: Int,
    private val blockId: String = ""
) {
    private val w = widthPx.coerceAtLeast(1)
    private val h = heightPx.coerceAtLeast(1)
    val bitmap: Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(bitmap)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val strokes = ArrayList<SceneInkStroke>()
    private val currentPoints = ArrayList<SceneInkPoint>()
    private var currentId = ""
    private var currentColor = 0xFF000000.toInt()
    private var currentWidth = 4f
    private var pendingDirty: SceneDirtyRect? = null
    private var released = false

    @Synchronized
    fun beginStroke(color: Int = 0xFF000000.toInt(), widthPx: Float = 4f): String {
        check(!released) { "InkOverlayService released" }
        currentId = "ink_${System.nanoTime()}"
        currentPoints.clear()
        currentColor = color
        currentWidth = if (widthPx.isFinite()) widthPx.coerceIn(0.5f, 256f) else 4f
        paint.color = currentColor
        paint.strokeWidth = currentWidth
        return currentId
    }

    /** 追加一个点并增量画到 overlay；返回本次变化脏区（可能为 null=完全在画布外）。 */
    @Synchronized
    fun addPoint(x: Float, y: Float, pressure: Float = 1f): SceneDirtyRect? {
        if (released || currentId.isEmpty()) return null
        val p = SceneInkPoint(x, y, pressure).sanitized()
        val prev = currentPoints.lastOrNull()
        currentPoints.add(p)
        if (prev == null) {
            canvas.drawPoint(p.x, p.y, paint)
        } else {
            canvas.drawLine(prev.x, prev.y, p.x, p.y, paint)
        }
        val pad = paint.strokeWidth * 0.5f + 1f
        val minX = minOf(prev?.x ?: p.x, p.x)
        val maxX = maxOf(prev?.x ?: p.x, p.x)
        val minY = minOf(prev?.y ?: p.y, p.y)
        val maxY = maxOf(prev?.y ?: p.y, p.y)
        val raw = SceneDirtyRect(
            kotlin.math.floor((minX - pad).toDouble()).toInt(),
            kotlin.math.floor((minY - pad).toDouble()).toInt(),
            kotlin.math.ceil((maxX + pad).toDouble()).toInt(),
            kotlin.math.ceil((maxY + pad).toDouble()).toInt()
        )
        val clamped = raw.clamp(w, h) ?: return null
        pendingDirty = pendingDirty?.union(clamped) ?: clamped
        return clamped
    }

    @Synchronized
    fun endStroke(): SceneInkStroke? {
        if (released || currentId.isEmpty() || currentPoints.isEmpty()) {
            currentId = ""
            currentPoints.clear()
            return null
        }
        val stroke = SceneInkStroke(currentId, currentPoints.toList(), currentColor, currentWidth)
        strokes.add(stroke)
        currentId = ""
        currentPoints.clear()
        return stroke
    }

    /** 取走并清空累计脏区（供 GL/2D 局部上传）。 */
    @Synchronized
    fun consumeDirty(): SceneDirtyRect? {
        val d = pendingDirty
        pendingDirty = null
        return d
    }

    @Synchronized
    fun clear(): SceneDirtyRect {
        if (!released) bitmap.eraseColor(Color.TRANSPARENT)
        strokes.clear()
        currentPoints.clear()
        currentId = ""
        val full = SceneDirtyRect.full(w, h)
        pendingDirty = full
        return full
    }

    @Synchronized
    fun overlaySpec(): SceneInkOverlaySpec = SceneInkOverlaySpec(blockId, strokes.toList())

    @Synchronized
    fun release() {
        if (released) return
        released = true
        currentPoints.clear()
        strokes.clear()
        currentId = ""
        pendingDirty = null
        try { if (!bitmap.isRecycled) bitmap.recycle() } catch (_: Throwable) {}
    }
}

/** 归一化纹理变换 → Android Matrix（与核心 SceneTextureTransformSpec.mapNormalized 同序）。 */
object TextureTransformMapper {
    fun toMatrix(spec: SceneTextureTransformSpec, widthPx: Float, heightPx: Float): Matrix {
        val s = spec.sanitized()
        val w = max(1f, widthPx)
        val h = max(1f, heightPx)
        val sx = if (s.flipX) -s.scaleX else s.scaleX
        val sy = if (s.flipY) -s.scaleY else s.scaleY
        val m = Matrix()
        m.postScale(sx, sy, w * 0.5f, h * 0.5f)
        m.postRotate(s.rotationDeg, w * 0.5f, h * 0.5f)
        m.postTranslate(s.offsetX * w, s.offsetY * h)
        return m
    }
}
