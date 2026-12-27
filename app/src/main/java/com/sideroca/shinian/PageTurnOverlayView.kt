package com.sideroca.shinian

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 翻页卷页动画覆盖层（Canvas 网格版）：
 *  - forward=true（下一页）：旧页绕左侧书脊向前翻/卷走，露出下面新页；
 *  - forward=false（上一页）：上一页从左侧翻回来盖住当前页；
 *  - 只处理当前一屏（传入的两张视口位图），文字/图片都随纸面弯曲。
 * 后续可把位图来源升级为 GL 实时媒体纹理（魔法报纸），此视图负责卷页网格与时间线。
 */
class PageTurnOverlayView(context: Context) : View(context) {

    var onFinished: (() -> Unit)? = null

    private var oldBmp: Bitmap? = null
    private var newBmp: Bitmap? = null
    private var forward = true
    private var progress = 0f
    private var animator: ValueAnimator? = null
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cols = 26
    private val rows = 30
    private var verts = FloatArray((cols + 1) * (rows + 1) * 2)

    init {
        setWillNotDraw(false)
        isClickable = true
    }

    fun start(old: Bitmap, new: Bitmap, forward: Boolean) {
        oldBmp?.recycle(); newBmp?.recycle()
        oldBmp = old
        newBmp = new
        this.forward = forward
        progress = 0f
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (forward) 420L else 380L
            interpolator = DecelerateInterpolator(1.15f)
            addUpdateListener { a ->
                progress = a.animatedValue as Float
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    finish()
                }
            })
            start()
        }
    }

    private fun finish() {
        try { oldBmp?.recycle() } catch (_: Throwable) {}
        try { newBmp?.recycle() } catch (_: Throwable) {}
        oldBmp = null
        newBmp = null
        onFinished?.invoke()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val old = oldBmp ?: return
        val new = newBmp ?: return
        val W = width.toFloat()
        val H = height.toFloat()
        if (W <= 0 || H <= 0) return
        // 底层：新页（先只在右侧/整幅铺开；旧页翻走时露出）
        if (forward) {
            canvas.drawBitmap(new, null, android.graphics.RectF(0f, 0f, W, H), paint)
            drawTurned(canvas, old, progress, W, H, outgoing = true)
        } else {
            canvas.drawBitmap(old, null, android.graphics.RectF(0f, 0f, W, H), paint)
            // 上一页从左侧翻回来
            drawTurned(canvas, new, 1f - progress, W, H, outgoing = false)
        }
        if (progress < 0.98f) postInvalidateOnAnimation()
    }

    /**
     * 把 bitmap 绕过左侧书脊的圆柱曲面变形画出。
     * outgoing=true：随着 t 0→1 页面翻走（旋转角到约 -165°）；
     * outgoing=false：t 作为“翻回进度”，t 从 1→0 时页面从侧立回到平面。
     */
    private fun drawTurned(canvas: Canvas, bitmap: Bitmap, t: Float, W: Float, H: Float, outgoing: Boolean) {
        val bw = bitmap.width.toFloat()
        val bh = bitmap.height.toFloat()
        if (bw <= 0f || bh <= 0f) return
        val sx = W / bw
        val sy = H / bh
        val k = 0
        var idx = 0
        for (r in 0..rows) {
            val v = r.toFloat() / rows
            val y = v * bh
            for (c in 0..cols) {
                val u = c.toFloat() / cols
                val x = u * bw
                // 越靠外侧的纸翻得越多，形成弯曲卷页而不是刚体平板
                val bend = 0.62f + 0.38f * u
                val angle = -PI.toFloat() * (if (outgoing) t else (1f - t)) * 0.92f * bend
                val ca = cos(angle)
                val sa = sin(angle)
                // 视差：旋转越深，纸面在 y 方向略微压缩并上翘
                val persp = 1f - 0.12f * kotlin.math.abs(sa) * u
                val x2 = x * ca
                val y2 = (y - bh * 0.5f) * persp + bh * 0.5f + (-sa) * (bh * 0.012f) * u
                verts[idx++] = (x2 * sx).coerceIn(-W * 0.5f, W * 1.1f)
                verts[idx++] = y2 * sy
            }
        }
        canvas.save()
        canvas.clipRect(0f, 0f, W, H)
        canvas.drawBitmapMesh(bitmap, cols, rows, verts, 0, null, 0, paint)
        // 卷起部分加一层淡淡的折影，避免纯平贴图感
        val a = (255 * 0.10f * kotlin.math.sin(t * PI.toFloat())).toInt().coerceIn(0, 50)
        if (a > 0) {
            shade.color = android.graphics.Color.argb(a, 0, 0, 0)
            canvas.drawRect(0f, 0f, W * (0.15f + 0.25f * (1f - t)), H, shade)
        }
        canvas.restore()
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        try { oldBmp?.recycle() } catch (_: Throwable) {}
        try { newBmp?.recycle() } catch (_: Throwable) {}
        oldBmp = null; newBmp = null
        super.onDetachedFromWindow()
    }
}
