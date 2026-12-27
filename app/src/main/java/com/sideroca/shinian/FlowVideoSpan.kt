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
import java.io.File

/**
 * 正文里的视频元素（B 方案）：
 *  - 作为 FlowElementSpan 参与单文字流排版（左浮/右浮/居中、可调宽）
 *  - 用 MediaMetadataRetriever 取首帧与宽高比；方向元数据 + 用户手动偏移统一成 effectiveRotation
 *  - 点击由 FlowEditActivity 打开媒体面板（页内播放/暂停/旋转），不再默认全屏播放
 *
 * 注意：实时播放层（MediaCodec/MediaExtractor）拿到的是编码原始帧，方向由 shader 统一按
 * `rotation` 旋转；静态首帧也按同一方向旋转，避免两层方向互相猜。
 */
class FlowVideoSpan(
    path: String,
    var widthPx: Int,
    var mode: String = Doc.FloatMode.INLINE,
    var lines: Float = 0f,
    rotationOffsetDeg: Int = 0,
    baseRotationDeg: Int? = null,
    x: Float? = null,
    y: Float? = null,
    shape: String = MediaShape.RECT,
    shapeRadius: Float = 0f,
    trustedBaseRotation: Boolean = false,
    skipNormalize: Boolean = false,
    preRawFrame: Bitmap? = null
) : ReplacementSpan(), FlowElementSpan {

    private var explicitX: Float = x ?: -1f
    private var explicitY: Float = y ?: -1f
    private var shapeName: String = shape
    private var cornerRadius: Float = shapeRadius

    /** 实际使用的文件路径：带旋转 metadata 的旧文件会被无损归一化为 .rot0.mp4（可能改变路径）。 */
    var path: String = path

    /** 用户手动旋转偏移（0/90/180/270），与文件 metadata rotation 相加。 */
    private var rotationOffset: Int = normalizeDeg(rotationOffsetDeg)
    private var baseRotation: Int = 0
    private var baseFrame: Bitmap? = null
    private var frame: Bitmap? = null
    private var intrinsicW: Int = 16
    private var intrinsicH: Int = 9
    /** 显示需要的总顺时针旋转角度（metadata + 用户偏移） */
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
        // 先把带旋转 metadata 的视频无损重封装成容器 rotation=0 的 .rot0.mp4，
        // 从源头消除解码器/MediaMetadataRetriever “偷偷再转一次”的机型差异；
        // 真实方向由本实例的 baseRotation + rotationOffset 显式决定。
        var normalizedUsed = false
        var normalizedRot = 0
        // 已有显式方向的视频（考官/手动结果）不再整文件重封装：onClick 新插入后重开笔记/首页卡片
        // 也无需重新 remux，避免启动卡顿。只有没有任何显式角度的旧视频才走旧归一化。
        if (!skipNormalize && baseRotationDeg == null) {
            try {
                val nr = VideoNormalizer.normalizeIfNeeded(this.path)
                normalizedRot = nr.rotationDeg
                if (nr.normalized && nr.path != this.path) {
                    this.path = nr.path
                    normalizedUsed = true
                }
            } catch (_: Throwable) {}
        }
        var r: MediaMetadataRetriever? = null
        try {
            r = MediaMetadataRetriever()
            r.setDataSource(path)
            val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            if (w > 0 && h > 0) { rawW = w; rawH = h }
            val metaDeg = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            baseRotation = when {
                // 考官（系统相册封面 vs 原始帧比对）给出的角度最高优先，包括明确选出的 0°
                baseRotationDeg != null && trustedBaseRotation -> normalizeDeg(baseRotationDeg)
                // B18 曾把误判的 base=0 写进旧笔记；若这次归一化实际探到非 0 旋转，纠正迁移
                normalizedUsed && normalizedRot != 0 && (baseRotationDeg == null || normalizeDeg(baseRotationDeg) == 0) ->
                    normalizeDeg(normalizedRot)
                baseRotationDeg != null -> normalizeDeg(baseRotationDeg)
                normalizedRot != 0 -> normalizeDeg(normalizedRot)
                else -> normalizeDeg(metaDeg)
            }
            // 静态首帧优先用 MediaCodec 原始帧：和页内 live 视频同一基准（raw + 显式 rotation），
            // 不再靠 MediaMetadataRetriever 猜它有没有预旋转（180°/方屏/旧文件会猜错）。
            val rawCache = File(path + ".rawframe.jpg")
            val rawFrame = preRawFrame ?: try {
                if (baseRotationDeg != null && rawCache.exists() && rawCache.length() > 200) {
                    android.graphics.BitmapFactory.decodeFile(rawCache.absolutePath)
                } else {
                    val decoded = VideoFrameDecoder.firstFrameRaw(path)
                    if (decoded != null && baseRotationDeg != null) {
                        try {
                            if (!rawCache.exists()) {
                                rawCache.outputStream().use { out ->
                                    decoded.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, out)
                                }
                            }
                        } catch (_: Throwable) {}
                    }
                    decoded
                }
            } catch (_: Throwable) { null }
            val f0 = rawFrame ?: r.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            if (f0 != null) {
                if (preRawFrame != null && baseRotationDeg != null) {
                    try {
                        val rc = File(path + ".rawframe.jpg")
                        if (!rc.exists()) rc.outputStream().use { out ->
                            preRawFrame.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, out)
                        }
                    } catch (_: Throwable) {}
                }
                val fromRawCodec = rawFrame != null
                if (rawW <= 0 || rawH <= 0) { rawW = f0.width; rawH = f0.height }
                // 仅当 MediaCodec 首帧失败、回退 MediaMetadataRetriever 时才保留旧的尺寸启发式
                val retrieverAlreadyRotated = !fromRawCodec && !normalizedUsed && baseRotationDeg == null &&
                    !path.endsWith(".rot0.mp4") &&
                    (baseRotation == 90 || baseRotation == 270) &&
                    rawW > 0 && rawH > 0 && rawW != rawH &&
                    f0.width == rawH && f0.height == rawW
                val upright: Bitmap
                if (baseRotation == 0 || retrieverAlreadyRotated) {
                    upright = f0
                } else {
                    val rotated = rotateBitmap(f0, baseRotation)
                    if (rotated !== f0) { try { f0.recycle() } catch (_: Throwable) {} }
                    upright = rotated
                }
                baseFrame = upright
                if (baseRotation == 0 && (rawW <= 0 || rawH <= 0)) {
                    rawW = upright.width
                    rawH = upright.height
                }
            } else if (rawW > 0 && rawH > 0) {
                // no frame; dimensions computed from metadata below
            }
            if (rawW <= 0 || rawH <= 0) { rawW = 16; rawH = 9 }
            rebuildDisplayFrame()
            Logs.w(
                "FlowVideoSpan",
                "方向: path=${File(path).name} norm=${normalizedUsed} raw=${rawW}x${rawH} mmr=$metaDeg probe=$normalizedRot base=$baseRotation off=$rotationOffset -> rot=$rotation"
            )
        } catch (_: Throwable) {
            rebuildDisplayFrame()
        } finally {
            try { r?.release() } catch (_: Throwable) {}
        }
    }

    private fun normalizeDeg(d: Int): Int = ((d % 360) + 360) % 360

    private fun rotateBitmap(src: Bitmap, degrees: Int): Bitmap {
        val d = normalizeDeg(degrees)
        if (d == 0) return src
        val m = android.graphics.Matrix().apply { postRotate(d.toFloat()) }
        val out = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        return out
    }

    private fun rebuildDisplayFrame() {
        val old = frame
        val base = baseFrame
        val off = rotationOffset
        rotation = normalizeDeg(baseRotation + off)
        if (base != null) {
            frame = if (off == 0) base else rotateBitmap(base, off)
            intrinsicW = frame!!.width.coerceAtLeast(1)
            intrinsicH = frame!!.height.coerceAtLeast(1)
            if (old != null && old !== base && old !== frame) {
                try { old.recycle() } catch (_: Throwable) {}
            }
        } else {
            val rotate90 = rotation == 90 || rotation == 270
            intrinsicW = if (rotate90) rawH else rawW
            intrinsicH = if (rotate90) rawW else rawH
            if (old != null) {
                try { old.recycle() } catch (_: Throwable) {}
                frame = null
            }
        }
    }

    /** 手动旋转当前视频 90°（顺时针）；静态与 live 共用 rotation。 */
    fun rotateBy90() { rotateBy(90) }

    fun rotateBy(deltaDeg: Int) {
        rotationOffset = normalizeDeg(rotationOffset + deltaDeg)
        rebuildDisplayFrame()
        Logs.w("FlowVideoSpan", "手动旋转: offset=$rotationOffset -> rot=$rotation path=${File(path).name}")
    }

    fun resetRotationOffset() {
        rotationOffset = 0
        rebuildDisplayFrame()
        Logs.w("FlowVideoSpan", "重置手动旋转: base=$baseRotation path=${File(path).name}")
    }

    override fun flowHasExplicitPlacement(): Boolean = explicitX >= 0f && explicitY >= 0f
    override fun flowX(): Float = explicitX
    override fun flowY(): Float = explicitY
    override fun flowSetPlacement(x: Float, y: Float) { explicitX = x; explicitY = y }
    override fun flowShape(): String = shapeName
    override fun flowShapeRadius(): Float = cornerRadius
    override fun flowSetShape(shape: String, radius: Float) { shapeName = shape; cornerRadius = radius }

    fun rotationOffsetDeg(): Int = rotationOffset

    /** 文件本身的源旋转（顺时针 0/90/180/270）；与用户手动偏移分开保存。 */
    fun baseRotationDeg(): Int = baseRotation

    fun aspectRatio(): Float = intrinsicH.toFloat() / intrinsicW.coerceAtLeast(1)
    fun mediaSize(): Pair<Int, Int> = intrinsicW.coerceAtLeast(1) to intrinsicH.coerceAtLeast(1)
    /** 编码帧原始宽高（未旋转）；供 MediaCodec/GL 缓冲尺寸参考。 */
    fun bufferSize(): Pair<Int, Int> = rawW.coerceAtLeast(1) to rawH.coerceAtLeast(1)
    private fun targetHeight(): Int =
        (widthPx.toFloat() * intrinsicH / intrinsicW.coerceAtLeast(1)).toInt().coerceAtLeast(1)

    fun release() {
        val f = frame
        val b = baseFrame
        if (f != null && f !== b) { try { f.recycle() } catch (_: Throwable) {} }
        if (b != null) { try { b.recycle() } catch (_: Throwable) {} }
        frame = null
        baseFrame = null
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
        val shapeSave = canvas.save()
        MediaShape.clip(canvas, left, top, right, bottom, shapeName, cornerRadius)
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
        // 中央播放按钮（静态兜底；live 层可用时上层会遮住）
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
        canvas.restoreToCount(shapeSave)
    }
}
