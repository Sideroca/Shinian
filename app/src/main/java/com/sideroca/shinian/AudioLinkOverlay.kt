package com.sideroca.shinian

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * 首页声音按钮「按住拖到卡片」的连线覆盖层。
 * 默认是笔直的银白细线（不是曲线/粗光柱）；可通过 HomeAudioLinkParams 调线宽/透明度/光晕/颜色，
 * 也可导入图片作为连线纹理。纯绘制、不接收触摸；由 MainActivity 在 Activity 级触摸分发里驱动。
 */
class AudioLinkOverlay(context: Context) : View(context) {

    private val density = resources.displayMetrics.density
    private var active = false
    private var ax = 0f
    private var ay = 0f
    private var fx = 0f
    private var fy = 0f
    private var targetRect: RectF? = null
    private var hasTarget = false

    private var params = HomeAudioLinkParams()
    private var customBitmap: Bitmap? = null
    private var customKey = ""
    private var customShader: BitmapShader? = null
    private val shaderMatrix = Matrix()

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val dotFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val dotHalo = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val ringGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    init {
        setWillNotDraw(false)
        isClickable = false
        isFocusable = false
        visibility = GONE
    }

    private fun withAlpha(c: Int, factor: Float): Int {
        val a = (((c ushr 24) and 0xFF) * factor).toInt().coerceIn(0, 255)
        return (c and 0x00FFFFFF) or (a shl 24)
    }

    private fun decodeLinkBitmap(path: String): Bitmap? {
        return try {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, o)
            val longSide = maxOf(o.outWidth, o.outHeight)
            var s = 1
            while (s < 16 && longSide / s > 1024) s *= 2
            BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s })
        } catch (_: Throwable) {
            null
        }
    }

    private fun reloadStyle() {
        params = HomeAudioLinkParams.fromJson(Settings.homeAudioLinkParamsJson())
        val f = Settings.homeAudioLinkImageFile(context)
        if (f.exists() && f.length() > 0) {
            val key = f.length().toString() + "|" + f.lastModified()
            if (key != customKey || customBitmap == null) {
                customBitmap?.let { if (!it.isRecycled) it.recycle() }
                customBitmap = decodeLinkBitmap(f.absolutePath)
                customKey = key
            }
            customShader = customBitmap?.let { bmp ->
                val mode = if (params.imageMode == "stretch") Shader.TileMode.CLAMP else Shader.TileMode.REPEAT
                BitmapShader(bmp, mode, Shader.TileMode.CLAMP)
            }
        } else {
            customBitmap = null
            customShader = null
            customKey = ""
        }
        val a = params.alphaPct / 100f
        val g = params.glowPct / 100f
        val w = params.widthDp * density
        // 精致的细线：白芯 + 很窄的银边 + 极淡外晕，绝不做成粗光柱
        corePaint.color = withAlpha(params.coreColor, a)
        outerPaint.color = withAlpha(params.outerColor, a)
        glowPaint.color = withAlpha(params.glowColor, a * g)
        corePaint.strokeWidth = w
        outerPaint.strokeWidth = w * 1.85f
        glowPaint.strokeWidth = w * 3.8f
        imagePaint.alpha = (255 * a).toInt().coerceIn(0, 255)
        dotFill.color = withAlpha(params.coreColor, a)
        dotHalo.color = withAlpha(params.glowColor, a * (0.35f + 0.65f * g))
        ringPaint.color = withAlpha(params.coreColor, a)
        ringGlowPaint.color = withAlpha(params.glowColor, a * (0.35f + 0.65f * g))
        ringPaint.strokeWidth = maxOf(1.2f, params.widthDp * 0.9f) * density
        ringGlowPaint.strokeWidth = maxOf(4f, params.widthDp * 3.2f) * density
    }

    fun begin(anchorX: Float, anchorY: Float) {
        reloadStyle()
        ax = anchorX
        ay = anchorY
        fx = anchorX
        fy = anchorY
        active = true
        visibility = VISIBLE
        invalidate()
    }

    fun update(fingerX: Float, fingerY: Float, target: RectF?) {
        fx = fingerX
        fy = fingerY
        targetRect = target
        hasTarget = target != null
        invalidate()
    }

    fun finish() {
        active = false
        targetRect = null
        hasTarget = false
        visibility = GONE
    }

    private fun drawCustomImageLine(canvas: Canvas, ex: Float, ey: Float) {
        val bmp = customBitmap ?: return
        val shader = customShader ?: return
        val dx = ex - ax
        val dy = ey - ay
        val length = hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(1f)
        val angle = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
        val thick = (params.widthDp * 2.0f * (params.imageScalePct / 100f) * density)
            .coerceAtLeast(2f * density)
        shaderMatrix.reset()
        if (params.imageMode == "stretch") {
            val sx = bmp.width / length
            val sy = bmp.height / thick
            shaderMatrix.setScale(sx, sy)
            shaderMatrix.postTranslate(0f, thick / 2f * sy)
        } else {
            val scale = bmp.height / thick
            shaderMatrix.setScale(scale, scale)
            shaderMatrix.postTranslate(0f, thick / 2f * scale)
        }
        shader.setLocalMatrix(shaderMatrix)
        imagePaint.shader = shader
        val save = canvas.save()
        canvas.translate(ax, ay)
        canvas.rotate(angle)
        canvas.drawRect(0f, -thick / 2f, length, thick / 2f, imagePaint)
        canvas.restoreToCount(save)
    }

    override fun onDraw(canvas: Canvas) {
        if (!active) return
        val ex = fx
        val ey = fy

        // 先画淡淡的外晕（如果光晕为 0 就几乎不可见），再画直白细线
        if (params.glowPct > 0) canvas.drawLine(ax, ay, ex, ey, glowPaint)
        if (customBitmap != null && customShader != null) {
            drawCustomImageLine(canvas, ex, ey)
        } else {
            canvas.drawLine(ax, ay, ex, ey, outerPaint)
            canvas.drawLine(ax, ay, ex, ey, corePaint)
        }

        // 两端精致小点（不要大圆球）
        val anchorHalo = maxOf(4.2f, params.widthDp * 2.4f) * density
        val anchorDot = maxOf(1.6f, params.widthDp * 0.95f) * density
        val fingerHalo = maxOf(6.0f, params.widthDp * 3.4f) * density
        val fingerDot = maxOf(2.0f, params.widthDp * 1.25f) * density
        canvas.drawCircle(ax, ay, anchorHalo, dotHalo)
        canvas.drawCircle(ax, ay, anchorDot, dotFill)
        canvas.drawCircle(ex, ey, fingerHalo, dotHalo)
        canvas.drawCircle(ex, ey, fingerDot, dotFill)

        // 目标卡片银白细描边
        val r = targetRect
        if (r != null) {
            val rr = 12f * density
            if (params.glowPct > 0) canvas.drawRoundRect(r, rr, rr, ringGlowPaint)
            canvas.drawRoundRect(r, rr, rr, ringPaint)
        }
    }
}
