package com.sideroca.shinian.editor.panel

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable

/** 操作面板壁纸：center-crop 铺满 + 圆角裁切 + 纸色半透明遮罩（保证按钮可读）。 */
class PanelWallDrawable(
    private val bmp: Bitmap,
    private val scrimColor: Int,
    private val topRadiusPx: Float = 0f,
    private val bottomRadiusPx: Float = 0f
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val scrim = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()
    private val shader = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    private var alphaScale = 1f

    init {
        paint.shader = shader
        scrim.color = scrimColor
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty || bmp.isRecycled) return
        val scale = maxOf(b.width().toFloat() / bmp.width, b.height().toFloat() / bmp.height)
        val dw = bmp.width * scale
        val dh = bmp.height * scale
        val m = Matrix()
        m.setScale(scale, scale)
        m.postTranslate(b.left + (b.width() - dw) / 2f, b.top + (b.height() - dh) / 2f)
        shader.setLocalMatrix(m)
        rect.set(b)
        path.reset()
        val radii = floatArrayOf(
            topRadiusPx, topRadiusPx, topRadiusPx, topRadiusPx,
            bottomRadiusPx, bottomRadiusPx, bottomRadiusPx, bottomRadiusPx
        )
        path.addRoundRect(rect, radii, Path.Direction.CW)
        val save = canvas.save()
        canvas.clipPath(path)
        canvas.drawRect(rect, paint)
        canvas.drawRect(rect, scrim)
        canvas.restoreToCount(save)
    }

    override fun setAlpha(alpha: Int) {
        alphaScale = alpha / 255f
        paint.alpha = alpha
        scrim.alpha = (android.graphics.Color.alpha(scrimColor) * alphaScale).toInt().coerceIn(0, 255)
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        scrim.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
