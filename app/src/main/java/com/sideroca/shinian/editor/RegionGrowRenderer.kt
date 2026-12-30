package com.sideroca.shinian.editor

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.Shader
import com.sideroca.shinian.core.layout.HintRect
import com.sideroca.shinian.core.layout.RegionGrowStyle
import kotlin.math.min

/**
 * 新横向区域“生长框”的 Android 绘制器（纯装饰，不参与布局/命中）。
 * 两条线从左上角出发：A 上边→右边→右下；B 左边→下边→右下；在右下角汇合。
 */
class RegionGrowRenderer {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val pathA = Path()
    private val pathB = Path()
    private val segment = Path()
    private val measure = PathMeasure()
    private val shaderMatrix = Matrix()

    fun draw(
        canvas: Canvas,
        rect: HintRect,
        style: RegionGrowStyle,
        progress: Float,
        alphaFactor: Float,
        density: Float,
        accentColor: Int,
        imageBitmap: Bitmap? = null
    ) {
        if (rect.width <= 0f || rect.height <= 0f) return
        val radius = min(style.cornerRadiusDp * density, min(rect.width, rect.height) / 2f).coerceAtLeast(0f)
        buildPaths(rect, radius)

        val width = (style.lineWidthDp * density).coerceAtLeast(1f)
        paint.strokeWidth = width
        val baseAlpha = ((style.alpha.coerceIn(0, 255)) * alphaFactor.coerceIn(0f, 1f)).toInt().coerceIn(0, 255)
        if (imageBitmap != null && !imageBitmap.isRecycled) {
            val shader = BitmapShader(imageBitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            val s = style.imageScale.coerceIn(0.1f, 6f)
            shaderMatrix.reset()
            shaderMatrix.setScale(s, s)
            shader.setLocalMatrix(shaderMatrix)
            paint.shader = shader
            paint.color = android.graphics.Color.WHITE
            val imageAlpha = (style.imageAlpha.coerceIn(0f, 1f) * baseAlpha).toInt()
            paint.alpha = imageAlpha.coerceIn(0, 255)
        } else {
            paint.shader = null
            val c = style.color ?: accentColor
            paint.color = (c and 0x00FFFFFF) or (baseAlpha shl 24)
        }

        val p = progress.coerceIn(0f, 1f)
        val fadeMode = style.mode == "fade"
        if (fadeMode) {
            paint.alpha = (paint.alpha * p).toInt().coerceIn(0, 255)
            canvas.drawPath(pathA, paint)
            canvas.drawPath(pathB, paint)
        } else {
            drawPartial(canvas, pathA, p)
            drawPartial(canvas, pathB, p)
        }
        paint.shader = null
    }

    private fun drawPartial(canvas: Canvas, path: Path, progress: Float) {
        if (progress >= 0.999f) {
            canvas.drawPath(path, paint)
            return
        }
        if (progress <= 0f) return
        measure.setPath(path, false)
        val len = measure.length
        if (len <= 0f) return
        segment.reset()
        measure.getSegment(0f, len * progress, segment, true)
        canvas.drawPath(segment, paint)
    }

    private fun buildPaths(rect: HintRect, r: Float) {
        val l = rect.left
        val t = rect.top
        val right = rect.right
        val b = rect.bottom
        pathA.reset()
        pathB.reset()
        if (r <= 0.01f) {
            pathA.moveTo(l, t); pathA.lineTo(right, t); pathA.lineTo(right, b)
            pathB.moveTo(l, t); pathB.lineTo(l, b); pathB.lineTo(right, b)
            return
        }
        // A：上边 → 右上圆角 → 右边 → 右下角
        pathA.moveTo(l, t)
        pathA.lineTo(right - r, t)
        pathA.quadTo(right, t, right, t + r)
        pathA.lineTo(right, b)
        // B：左边 → 左下圆角 → 下边 → 右下角
        pathB.moveTo(l, t)
        pathB.lineTo(l, b - r)
        pathB.quadTo(l, b, l + r, b)
        pathB.lineTo(right, b)
    }
}
