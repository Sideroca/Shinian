package com.sideroca.shinian.editor

import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import android.view.ViewOutlineProvider
import com.sideroca.shinian.core.model.MediaBox
import com.sideroca.shinian.core.model.MediaFootprint
import com.sideroca.shinian.core.model.MediaGeometry
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.MediaShape
import kotlin.math.min

/**
 * 媒体显示形状（统一轮廓 [MediaFootprint]）的 Android 绘制/裁切适配。
 * 纯几何在 core/model/MediaGeometry；这里只把同一份归一化 footprint rings 映射到目标矩形，
 * 供静态绘制、视频/GIF 覆盖层、燃烧删除局部画面复用；占位/排版/面积仍由 core 的占位框负责。
 *
 * 兼容读取顺序由 [MediaGeometry.footprintOf] 统一决定：显式 footprint 优先，旧 shape/customPolygonPoints
 * 只作为没有 footprint 时的派生来源（不再在这里另读一套旧字段）。
 */
object MediaShapeRender {

    /** 形状相关缓存 key（含显式 footprint，形状/洞变化能刷新视频/GIF 容器遮罩）。 */
    fun shapeKey(pl: MediaPlacement): String =
        "${pl.shape.name}|${pl.cornerRadius}|${pl.shapeAspectRatio}|${pl.customShapePath}|${pl.customPolygonPoints}|${pl.footprint}"

    /**
     * 把当前生效轮廓（显式 footprint 或旧字段派生）映射到目标矩形，返回 EVEN_ODD Path（支持洞/凹多边形）。
     * 与 EditorPageRenderer/MediaMaskedFrameLayout/命中链使用同一份 MediaFootprint 数据。
     */
    fun pathFor(pl: MediaPlacement, rect: RectF): Path {
        val path = Path()
        if (rect.width() <= 0f || rect.height() <= 0f) return path
        path.fillType = Path.FillType.EVEN_ODD
        val fp = MediaGeometry.footprintOf(pl)
        appendFootprint(path, fp, rect)
        return path
    }

    /** 在已变换到显示框坐标的 Canvas 上按统一轮廓裁切（纯矩形走 clipRect 快路径）。 */
    fun clip(canvas: Canvas, pl: MediaPlacement, rect: RectF) {
        if (pl.footprint == null && pl.shape == MediaShape.RECT) {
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
        val path = Path()
        if (rect.width() <= 0f || rect.height() <= 0f) return path
        path.fillType = Path.FillType.EVEN_ODD
        appendFootprint(path, MediaGeometry.footprintOf(pl), rect)
        return path
    }

    private fun appendFootprint(path: Path, fp: MediaFootprint, rect: RectF) {
        val w = rect.width()
        val h = rect.height()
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
    }

    /** 给视频/GIF 覆盖层容器设置与渲染器相同的形状裁切（支持显式 footprint 优先）。 */
    fun applyViewClip(view: View, pl: MediaPlacement) {
        if (pl.footprint == null && pl.shape == MediaShape.RECT) {
            view.clipToOutline = false
            view.invalidateOutline()
            return
        }
        view.clipToOutline = true
        view.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, outline: Outline) {
                val w = v.width
                val h = v.height
                if (w <= 0 || h <= 0) return
                try {
                    val rect = RectF(0f, 0f, w.toFloat(), h.toFloat())
                    // 无显式 footprint 的旧形状仍用原生 outline（圆角/椭圆更精确）；
                    // 有显式 footprint（可能含洞/凹口）时用同一路径，Outline 不支持非凸则回退矩形。
                    if (pl.footprint == null) {
                        when (pl.shape) {
                            MediaShape.RECT -> outline.setRect(0, 0, w, h)
                            MediaShape.ROUND -> {
                                val r = MediaGeometry.effectiveCornerRadius(pl, MediaBox(0f, 0f, w.toFloat(), h.toFloat()))
                                outline.setRoundRect(0, 0, w, h, r)
                            }
                            MediaShape.CIRCLE, MediaShape.OVAL -> outline.setOval(0, 0, w, h)
                            MediaShape.CAPSULE -> outline.setRoundRect(0, 0, w, h, min(w, h) / 2f)
                            MediaShape.CUSTOM -> {
                                val path = pathFor(pl, rect)
                                try {
                                    outline.setConvexPath(path)
                                } catch (_: Throwable) {
                                    outline.setRect(0, 0, w, h)
                                }
                            }
                        }
                    } else {
                        val path = pathFor(pl, rect)
                        try {
                            outline.setConvexPath(path)
                        } catch (_: Throwable) {
                            outline.setRect(0, 0, w, h)
                        }
                    }
                } catch (_: Throwable) {
                    outline.setRect(0, 0, w, h)
                }
            }
        }
        view.invalidateOutline()
    }
}
