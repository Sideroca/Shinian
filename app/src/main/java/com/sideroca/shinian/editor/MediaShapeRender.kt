package com.sideroca.shinian.editor

import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import android.view.ViewOutlineProvider
import androidx.core.graphics.PathParser
import com.sideroca.shinian.core.model.MediaGeometry
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.MediaPolygonGeometry
import com.sideroca.shinian.core.model.MediaShape
import kotlin.math.min

/**
 * 媒体显示形状（矩形/圆角/圆/椭圆/胶囊/预留自定义 Path 或多边形）的 Android 绘制/裁切适配。
 * 纯几何在 core/model/MediaGeometry；这里只把同一个显示框裁成同一视觉形状，
 * 供静态绘制、视频/GIF 覆盖层、燃烧删除局部画面复用；占位/命中仍由 core 的占位框负责。
 */
object MediaShapeRender {

    /** 形状相关缓存 key（不含位置/尺寸）。 */
    fun shapeKey(pl: MediaPlacement): String =
        "${pl.shape.name}|${pl.cornerRadius}|${pl.shapeAspectRatio}|${pl.customShapePath}|${pl.customPolygonPoints}"

    /** 显示框内的形状路径（rect 已是显示框坐标；CUSTOM 坐标按 rect 局部像素/归一化多边形解析）。 */
    fun pathFor(pl: MediaPlacement, rect: RectF): Path {
        val path = Path()
        if (rect.width() <= 0f || rect.height() <= 0f) return path
        when (pl.shape) {
            MediaShape.RECT -> path.addRect(rect, Path.Direction.CW)
            MediaShape.ROUND -> {
                val r = MediaGeometry.effectiveCornerRadius(pl, com.sideroca.shinian.core.model.MediaBox(
                    rect.left, rect.top, rect.right, rect.bottom
                ))
                path.addRoundRect(rect, r, r, Path.Direction.CW)
            }
            MediaShape.CIRCLE, MediaShape.OVAL -> path.addOval(rect, Path.Direction.CW)
            MediaShape.CAPSULE -> {
                val r = min(rect.width(), rect.height()) / 2f
                path.addRoundRect(rect, r, r, Path.Direction.CW)
            }
            MediaShape.CUSTOM -> {
                val custom = customPath(pl, rect)
                if (custom != null) path.set(custom) else path.addRect(rect, Path.Direction.CW)
            }
        }
        return path
    }

    /** 在已变换到显示框坐标的 Canvas 上按显示形状裁切（RECT 走 clipRect 快路径）。 */
    fun clip(canvas: Canvas, pl: MediaPlacement, rect: RectF) {
        if (pl.shape == MediaShape.RECT) {
            canvas.clipRect(rect)
        } else {
            canvas.clipPath(pathFor(pl, rect))
        }
    }

    /** 页内坐标的统一可见轮廓路径（静态渲染/命中/燃烧裁剪共用）。 */
    fun footprintPagePath(pl: MediaPlacement): Path {
        val fp = MediaGeometry.pageFootprint(pl)
        val path = Path()
        path.fillType = Path.FillType.EVEN_ODD
        for (ring in fp.rings) {
            val pts = ring.points
            if (pts.size < 3) continue
            for ((i, p) in pts.withIndex()) {
                if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
            }
            path.close()
        }
        return path
    }

    /** 归一化轮廓映射到本地矩形（视频/GIF 容器本地裁剪用，随容器旋转/缩放）。 */
    fun footprintLocalPath(pl: MediaPlacement, rect: RectF): Path {
        val fp = MediaGeometry.footprintOf(pl)
        val path = Path()
        path.fillType = Path.FillType.EVEN_ODD
        val w = rect.width(); val h = rect.height()
        for (ring in fp.rings) {
            val pts = ring.points
            if (pts.size < 3) continue
            for ((i, p) in pts.withIndex()) {
                val x = rect.left + p.x.coerceIn(0f, 1f) * w
                val y = rect.top + p.y.coerceIn(0f, 1f) * h
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
        }
        return path
    }

    /** 给视频/GIF 覆盖层容器设置与渲染器相同的形状裁切。 */
    fun applyViewClip(view: View, pl: MediaPlacement) {
        val shape = pl.shape
        view.clipToOutline = shape != MediaShape.RECT
        view.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, outline: Outline) {
                val w = v.width
                val h = v.height
                if (w <= 0 || h <= 0) return
                try {
                    when (shape) {
                        MediaShape.RECT -> outline.setRect(0, 0, w, h)
                        MediaShape.ROUND -> {
                            val r = MediaGeometry.effectiveCornerRadius(pl, com.sideroca.shinian.core.model.MediaBox(
                                0f, 0f, w.toFloat(), h.toFloat()
                            ))
                            outline.setRoundRect(0, 0, w, h, r)
                        }
                        MediaShape.CIRCLE, MediaShape.OVAL -> outline.setOval(0, 0, w, h)
                        MediaShape.CAPSULE -> outline.setRoundRect(0, 0, w, h, min(w, h) / 2f)
                        MediaShape.CUSTOM -> {
                            val path = pathFor(pl, RectF(0f, 0f, w.toFloat(), h.toFloat()))
                            try {
                                outline.setConvexPath(path)
                            } catch (_: Throwable) {
                                outline.setRect(0, 0, w, h)
                            }
                        }
                    }
                } catch (_: Throwable) {
                    outline.setRect(0, 0, w, h)
                }
            }
        }
        view.invalidateOutline()
    }

    private fun customPath(pl: MediaPlacement, rect: RectF): Path? {
        val rawPath = pl.customShapePath.trim()
        if (rawPath.isNotEmpty()) {
            try {
                val parsed = PathParser.createPathFromPathData(rawPath) ?: return null
                val m = Matrix()
                m.setTranslate(rect.left, rect.top)
                parsed.transform(m)
                return parsed
            } catch (_: Throwable) {
                // 继续尝试多边形接口
            }
        }
        return polygonPath(pl.customPolygonPoints, rect)
    }

    private fun polygonPath(raw: String, rect: RectF): Path? {
        // 与多边形点编辑器共用 core 解析：0..1 归一化或旧数据局部像素（按显示框换算）。
        val points = MediaPolygonGeometry.parse(raw, rect.width(), rect.height())
        if (points.size < 3) return null
        val w = rect.width()
        val h = rect.height()
        val path = Path()
        points.forEachIndexed { i, p ->
            val px = rect.left + p.x * w
            val py = rect.top + p.y * h
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        return path
    }
}
