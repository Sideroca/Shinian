package com.sideroca.shinian.paper
import com.sideroca.shinian.*

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.Drawable
import kotlin.math.max

/** 把当前页透明内容位图 + 纸色/背景图/视频帧/蒙层烘成不透明“纸页”位图（翻页 GL 纹理用）。 */
object PagePaperBaker {
    fun bake(
        content: Bitmap,
        vw: Int,
        vh: Int,
        paperColor: Int,
        scrimColor: Int,
        bgDrawable: Drawable?,
        bgVideoFrame: Bitmap?
    ): Bitmap {
        val out = Bitmap.createBitmap(vw.coerceAtLeast(1), vh.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(paperColor)
        if (bgDrawable != null) {
            try {
                val iw = bgDrawable.intrinsicWidth
                val ih = bgDrawable.intrinsicHeight
                if (iw > 0 && ih > 0) {
                    val scale = max(vw.toFloat() / iw, vh.toFloat() / ih)
                    val dw = iw * scale
                    val dh = ih * scale
                    c.save()
                    c.translate((vw - dw) / 2f, (vh - dh) / 2f)
                    c.scale(scale, scale)
                    bgDrawable.setBounds(0, 0, iw, ih)
                    bgDrawable.draw(c)
                    c.restore()
                }
            } catch (_: Throwable) {}
        }
        if (bgVideoFrame != null && !bgVideoFrame.isRecycled) {
            try {
                c.drawBitmap(bgVideoFrame, null, android.graphics.Rect(0, 0, vw, vh), Paint(Paint.FILTER_BITMAP_FLAG))
            } catch (_: Throwable) {}
        }
        c.drawColor(scrimColor)
        c.drawBitmap(content, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    fun scrimArgb(paperColor: Int, scrimPct: Int): Int =
        (paperColor and 0x00FFFFFF) or ((scrimPct.coerceIn(0, 100) * 255 / 100) shl 24)
}
