package com.sideroca.shinian

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import java.io.File

/**
 * 正文视频右下角的方形声音按钮层（位于 GL live 层之上）。
 * · 默认画浅白色听筒/喇叭图标；静音时画斜杠，开启时画声波；
 * · 透明度、导入自定义图标在设置里改；透明度调到 0 就是完全隐形按钮；
 * · 只有点中按钮方块才消费触摸，其余事件穿透给下面的编辑器。
 */
class VideoSoundOverlayView(context: Context) : View(context) {
    data class Item(val path: String, val rect: RectF, val enabled: Boolean)

    private var items: List<Item> = emptyList()
    private var pressedPath: String? = null
    private var pressedInside = false
    private var customPathCached = ""
    private var customBmp: Bitmap? = null
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var longPressRunnable: Runnable? = null
    private var downX = 0f
    private var downY = 0f
    private var longPressFired = false
    private val touchSlop = android.view.ViewConfiguration.get(context).scaledTouchSlop

    var onToggleSound: ((String) -> Unit)? = null
    /** 长按视频右下角（尤其是视频缩小后命中区覆盖整块视频时）：仍然能召唤媒体卡片。 */
    var onLongPressSound: ((String) -> Unit)? = null

    private val d = resources.displayMetrics.density
    private fun dp(v: Float) = v * d
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000 }
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val tmpRect = RectF()
    private val tmpPath = Path()
    private val waveRect = RectF()

    fun setItems(list: List<Item>) {
        items = list
        invalidate()
    }

    /** 视觉上画的图标方块：小一些，精致。 */
    private fun visualRect(r: RectF): RectF {
        val side = (minOf(r.width(), r.height()) * 0.18f).coerceIn(dp(22f), dp(34f))
        val margin = dp(5f)
        val right = r.right - margin
        val bottom = r.bottom - margin
        return RectF(right - side, bottom - side, right, bottom)
    }

    /** 实际点击判定范围：和视觉图标同心，但方形更大（不小于 44dp），好点中。 */
    private fun buttonRect(r: RectF): RectF {
        val vis = visualRect(r)
        val hitSide = maxOf(vis.width(), dp(44f))
        val cx = vis.centerX()
        val cy = vis.centerY()
        val half = hitSide / 2f
        val left = (cx - half).coerceAtLeast(r.left + 1f)
        val top = (cy - half).coerceAtLeast(r.top + 1f)
        val right = (cx + half).coerceAtMost(r.right - 1f)
        val bottom = (cy + half).coerceAtMost(r.bottom - 1f)
        return RectF(left, top, right, bottom)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val hit = items.lastOrNull { buttonRect(it.rect).contains(event.x, event.y) }
                if (hit == null) {
                    pressedPath = null
                    return false
                }
                pressedPath = hit.path
                pressedInside = true
                longPressFired = false
                downX = event.x; downY = event.y
                longPressRunnable?.let { handler.removeCallbacks(it) }
                val path = hit.path
                val r = Runnable {
                    if (pressedPath == path) {
                        longPressFired = true
                        pressedInside = false
                        onLongPressSound?.invoke(path)
                    }
                }
                longPressRunnable = r
                handler.postDelayed(r, 420L)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val p = pressedPath ?: return false
                if (kotlin.math.abs(event.x - downX) > touchSlop || kotlin.math.abs(event.y - downY) > touchSlop) {
                    longPressRunnable?.let { handler.removeCallbacks(it) }
                }
                val hit = items.firstOrNull { it.path == p }
                pressedInside = hit != null && buttonRect(hit.rect).contains(event.x, event.y)
                return true
            }
            MotionEvent.ACTION_UP -> {
                val p = pressedPath ?: return false
                val wasLong = longPressFired
                longPressRunnable?.let { handler.removeCallbacks(it) }
                pressedPath = null
                longPressFired = false
                if (!wasLong && pressedInside) onToggleSound?.invoke(p)
                pressedInside = false
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                longPressRunnable?.let { handler.removeCallbacks(it) }
                pressedPath = null
                longPressFired = false
                pressedInside = false
                return true
            }
        }
        return false
    }

    override fun onDraw(canvas: Canvas) {
        val alpha = Settings.videoSoundButtonAlpha().coerceIn(0, 100) / 100f
        if (alpha <= 0.001f || items.isEmpty()) return
        val cp = Settings.videoSoundIconPath()
        if (cp != customPathCached) {
            customPathCached = cp
            try { customBmp?.recycle() } catch (_: Throwable) {}
            customBmp = if (cp.isNotEmpty() && File(cp).exists()) BitmapFactory.decodeFile(cp) else null
        }
        for (it in items) {
            val br = visualRect(it.rect)
            if (br.right <= 0f || br.left >= width || br.bottom <= 0f || br.top >= height) continue
            // 很淡的圆形底，让浅白图标在亮画面也能看清；透明度随设置整体变化
            bgPaint.alpha = (90 * alpha).toInt().coerceIn(0, 255)
            canvas.drawCircle(br.centerX(), br.centerY(), br.width() * 0.48f, bgPaint)
            val a = (255 * alpha).toInt().coerceIn(0, 255)
            val bmp = customBmp
            if (bmp != null && !bmp.isRecycled) {
                bmpPaint.alpha = a
                canvas.drawBitmap(bmp, null, tmpRect.apply { set(br.left + br.width() * 0.12f, br.top + br.height() * 0.12f, br.right - br.width() * 0.12f, br.bottom - br.height() * 0.12f) }, bmpPaint)
            } else {
                drawDefaultSpeaker(canvas, br, it.enabled, a)
            }
        }
    }

    private fun drawDefaultSpeaker(canvas: Canvas, box: RectF, enabled: Boolean, alpha: Int) {
        val cx = box.centerX()
        val cy = box.centerY()
        val s = box.width() * 0.58f
        iconPaint.alpha = alpha
        linePaint.alpha = alpha
        tmpPath.reset()
        // 小方块 + 喇叭锥
        tmpPath.addRoundRect(RectF(cx - s * 0.48f, cy - s * 0.20f, cx - s * 0.18f, cy + s * 0.20f), s * 0.05f, s * 0.05f, Path.Direction.CW)
        tmpPath.moveTo(cx - s * 0.20f, cy - s * 0.20f)
        tmpPath.lineTo(cx + s * 0.16f, cy - s * 0.48f)
        tmpPath.lineTo(cx + s * 0.16f, cy + s * 0.48f)
        tmpPath.lineTo(cx - s * 0.20f, cy + s * 0.20f)
        tmpPath.close()
        canvas.drawPath(tmpPath, iconPaint)
        if (enabled) {
            linePaint.strokeWidth = s * 0.10f
            waveRect.set(cx - s * 0.02f, cy - s * 0.28f, cx + s * 0.50f, cy + s * 0.28f)
            canvas.drawArc(waveRect, -45f, 90f, false, linePaint)
            waveRect.set(cx - s * 0.18f, cy - s * 0.46f, cx + s * 0.74f, cy + s * 0.46f)
            canvas.drawArc(waveRect, -42f, 84f, false, linePaint)
        } else {
            linePaint.strokeWidth = s * 0.12f
            canvas.drawLine(cx + s * 0.20f, cy - s * 0.26f, cx + s * 0.56f, cy + s * 0.26f, linePaint)
            canvas.drawLine(cx + s * 0.56f, cy - s * 0.26f, cx + s * 0.20f, cy + s * 0.26f, linePaint)
        }
    }
}
