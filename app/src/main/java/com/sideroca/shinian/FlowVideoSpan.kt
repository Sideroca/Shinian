package com.sideroca.shinian

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.media.MediaMetadataRetriever
import android.text.style.ReplacementSpan

/**
 * 正文里的视频元素（B 方案）：
 *  - 作为 FlowElementSpan 参与单文字流排版（随文/左浮/右浮/居中、可调宽）
 *  - 用 MediaMetadataRetriever 取首帧与宽高比，绘制缩略图 + 播放按钮
 *  - 点击由 FlowEditActivity 弹出播放器播放本地文件
 * 后续魔法报纸渲染层会在同一 FlowElementSpan 上画实时视频纹理，不改数据模型。
 */
class FlowVideoSpan(
    val path: String,
    var widthPx: Int,
    var mode: String = Doc.FloatMode.INLINE,
    var lines: Float = 0f
) : ReplacementSpan(), FlowElementSpan {

    private var frame: Bitmap? = null
    private var intrinsicW: Int = 16
    private var intrinsicH: Int = 9
    /** 显示需要的顺时针旋转角度（0/90/180/270） */
    var rotation: Int = 0
        private set
    private var rawW: Int = 16
    private var rawH: Int = 9
    private val imgPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val playBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99000000.toInt() }
    private val playFg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val pathTri = Path()
    private val src = Rect()
    private val dst = RectF()

    init {
        var r: MediaMetadataRetriever? = null
        try {
            r = MediaMetadataRetriever()
            r.setDataSource(path)
            val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            if (w > 0 && h > 0) { rawW = w; rawH = h }
            val deg = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            rotation = ((deg % 360) + 360) % 360
            val f0 = r.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            if (f0 != null) {
                val f = if (rotation != 0) rotateBitmap(f0, rotation) else f0
                frame = f
                intrinsicW = f.width
                intrinsicH = f.height
                if (rotation == 0 && (w <= 0 || h <= 0)) { rawW = f.width; rawH = f.height }
            } else if (w > 0 && h > 0) {
                if (rotation == 90 || rotation == 270) {
                    intrinsicW = h; intrinsicH = w
                } else {
                    intrinsicW = w; intrinsicH = h
                }
            }
            if (rawW <= 0 || rawH <= 0) { rawW = intrinsicW; rawH = intrinsicH }
        } catch (_: Throwable) {
        } finally {
            try { r?.release() } catch (_: Throwable) {}
        }
    }


    private fun rotateBitmap(src: Bitmap, degrees: Int): Bitmap {
        if (degrees % 360 == 0) return src
        val m = android.graphics.Matrix().apply { postRotate(degrees.toFloat()) }
        val out = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        if (out !== src) {
            try { src.recycle() } catch (_: Throwable) {}
        }
        return out
    }

    fun aspectRatio(): Float = intrinsicH.toFloat() / intrinsicW.coerceAtLeast(1)
    fun mediaSize(): Pair<Int, Int> = intrinsicW.coerceAtLeast(1) to intrinsicH.coerceAtLeast(1)
    /** 编码帧原始宽高（未按 rotation 旋转）；GL 的 SurfaceTexture 缓冲尺寸用这个。 */
    fun bufferSize(): Pair<Int, Int> = rawW.coerceAtLeast(1) to rawH.coerceAtLeast(1)
    private fun targetHeight(): Int =
        (widthPx.toFloat() * intrinsicH / intrinsicW.coerceAtLeast(1)).toInt().coerceAtLeast(1)

    fun release() {
        try { frame?.recycle() } catch (_: Throwable) {}
        frame = null
    }

    override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        val h = targetHeight()
        if (fm != null) {
            val half = (h + 1) / 2
            val pf = paint.fontMetricsInt
            fm.ascent = minOf(pf.ascent, -half)
            fm.descent = maxOf(pf.descent, h - half)
            fm.top = fm.ascent
            fm.bottom = fm.descent
        }
        return widthPx
    }

    override fun draw(canvas: Canvas, text: CharSequence?, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
        val h = targetHeight()
        val t = (y - (h + 1) / 2).toFloat()
        drawFlow(canvas, x, t, x + widthPx, t + h, paint)
    }

    override fun flowKind(): String = "video"
    override fun flowMode(): String = mode
    override fun flowWidthPx(): Float = widthPx.toFloat()
    override fun flowHeightPx(): Float = targetHeight().toFloat()
    override fun flowSetWidthPx(px: Float) { widthPx = px.toInt().coerceAtLeast(1) }
    override fun flowSetMode(mode: String) { this.mode = mode }

    override fun drawFlow(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float, paint: Paint?) {
        if (right <= left || bottom <= top) return
        val w = right - left
        val h = bottom - top
        val b = frame
        if (b != null && !b.isRecycled) {
            val targetAspect = w / h
            val srcAspect = b.width.toFloat() / b.height.coerceAtLeast(1)
            if (srcAspect > targetAspect) {
                val cw = (b.height * targetAspect).toInt().coerceIn(1, b.width)
                val sx = (b.width - cw) / 2
                src.set(sx, 0, sx + cw, b.height)
            } else {
                val ch = (b.width / targetAspect).toInt().coerceIn(1, b.height)
                val sy = (b.height - ch) / 2
                src.set(0, sy, b.width, sy + ch)
            }
            dst.set(left, top, right, bottom)
            canvas.drawBitmap(b, src, dst, imgPaint)
        } else {
            boxPaint.color = 0xFF2A2A2A.toInt()
            canvas.drawRoundRect(dst.apply { set(left, top, right, bottom) }, 6f, 6f, boxPaint)
        }
        // 中央播放按钮
        val r = minOf(w, h) * 0.16f
        val cx = (left + right) / 2f
        val cy = (top + bottom) / 2f
        canvas.drawCircle(cx, cy, r, playBg)
        pathTri.reset()
        pathTri.moveTo(cx - r * 0.28f, cy - r * 0.48f)
        pathTri.lineTo(cx + r * 0.52f, cy)
        pathTri.lineTo(cx - r * 0.28f, cy + r * 0.48f)
        pathTri.close()
        canvas.drawPath(pathTri, playFg)
    }
}
